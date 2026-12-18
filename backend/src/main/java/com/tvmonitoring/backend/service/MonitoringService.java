package com.tvmonitoring.backend.service;

import com.tvmonitoring.backend.controller.ApiProblem;
import com.tvmonitoring.backend.dto.MonitoringPayloads.ApplicationInventory;
import com.tvmonitoring.backend.dto.MonitoringPayloads.ApplicationResponse;
import com.tvmonitoring.backend.dto.MonitoringPayloads.ApplicationPage;
import com.tvmonitoring.backend.dto.MonitoringPayloads.ApplicationSnapshot;
import com.tvmonitoring.backend.dto.MonitoringPayloads.DailyUsageSnapshot;
import com.tvmonitoring.backend.dto.MonitoringPayloads.DeviceInfoResponse;
import com.tvmonitoring.backend.dto.MonitoringPayloads.DeviceInfoSnapshot;
import com.tvmonitoring.backend.dto.MonitoringPayloads.SyncRequest;
import com.tvmonitoring.backend.dto.MonitoringPayloads.SyncResponse;
import com.tvmonitoring.backend.dto.PolicyPayloads.PolicySyncResponse;
import com.tvmonitoring.backend.dto.MonitoringPayloads.UsagePage;
import com.tvmonitoring.backend.dto.MonitoringPayloads.UsageResponse;
import com.tvmonitoring.backend.dto.MonitoringPayloads.UsageSummaryItem;
import com.tvmonitoring.backend.dto.MonitoringPayloads.UsageSummaryResponse;
import com.tvmonitoring.backend.entity.DailyAppUsage;
import com.tvmonitoring.backend.entity.Device;
import com.tvmonitoring.backend.entity.DeviceApplication;
import com.tvmonitoring.backend.repository.DailyAppUsageRepository;
import com.tvmonitoring.backend.repository.DeviceApplicationRepository;
import com.tvmonitoring.backend.repository.DeviceRepository;
import com.tvmonitoring.backend.repository.DeviceTokenRepository;
import com.tvmonitoring.backend.security.SecurityConfiguration.DevicePrincipal;
import jakarta.validation.Valid;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class MonitoringService {
    private static final int MAX_QUERY_ROWS = 10_000;
    private static final int MAX_PAGE_SIZE = 100;

    private final DeviceRepository devices;
    private final DeviceTokenRepository tokens;
    private final DeviceApplicationRepository applications;
    private final DailyAppUsageRepository usage;
    private final Clock clock;
    private final PolicyService policies;

    public MonitoringService(DeviceRepository devices, DeviceTokenRepository tokens,
            DeviceApplicationRepository applications, DailyAppUsageRepository usage, Clock clock,
            PolicyService policies) {
        this.devices = devices;
        this.tokens = tokens;
        this.applications = applications;
        this.usage = usage;
        this.clock = clock;
        this.policies = policies;
    }

    @Transactional
    public SyncResponse sync(DevicePrincipal principal, @Valid SyncRequest request) {
        Device device = devices.lockActive(principal.id()).orElseThrow(MonitoringService::invalidToken);
        tokens.lockActive(principal.tokenId(), principal.id()).orElseThrow(MonitoringService::invalidToken);
        LocalDateTime now = now();
        if (request.deviceInfo() != null && device.acceptsDeviceInfo(toUtc(request.deviceInfo().capturedAt()))) {
            applyDeviceInfo(device, request.deviceInfo(), now);
        }
        if (request.applicationInventory() != null &&
                device.acceptsInventory(toUtc(request.applicationInventory().capturedAt()))) {
            applyInventory(device, request.applicationInventory(), now);
        }
        if (request.dailyUsage() != null) {
            applyUsage(device, request.dailyUsage(), now);
        }
        device.seen(now);
        if (request.policyMutation() != null) policies.mutate(device, request.policyMutation());
        PolicySyncResponse policySync = policies.synchronize(device, request.knownPolicyRevision(),
                request.policyViolations(), now);
        return new SyncResponse("SYNCED", device.id(), now.toInstant(ZoneOffset.UTC),
                policySync.policyRevision(), request.policyMutation() == null ? null : request.policyMutation().mutationId(),
                policySync.policiesChanged(), policySync.policies());
    }

    @Transactional(readOnly = true)
    public DeviceInfoResponse info(long parentId, long deviceId) {
        return devices.findByIdAndOwnerIdAndUnpairedAtIsNull(deviceId, parentId)
                .map(MonitoringService::infoResponse).orElseThrow(MonitoringService::notFound);
    }

    @Transactional(readOnly = true)
    public ApplicationPage applications(long parentId, long deviceId,
            boolean includeAbsent, int page, int size) {
        requirePage(page, size);
        requireOwned(parentId, deviceId);
        var result = includeAbsent
                ? applications.findByDeviceIdOrderByAppNameAscPackageNameAsc(deviceId, PageRequest.of(page, size))
                : applications.findByDeviceIdAndPresentTrueOrderByAppNameAscPackageNameAsc(deviceId, PageRequest.of(page, size));
        return new ApplicationPage(result.getContent().stream().map(MonitoringService::applicationResponse).toList(),
                page, size, result.hasNext());
    }

    @Transactional(readOnly = true)
    public UsagePage usage(long parentId, long deviceId, LocalDate from, LocalDate to,
            String packageName, int page, int size) {
        validateRange(from, to);
        requirePage(page, size);
        requireOwned(parentId, deviceId);
        List<DailyAppUsage> rows = usage.findRange(deviceId, from, to, normalizePackage(packageName));
        if (rows.size() > MAX_QUERY_ROWS) throw tooLarge();
        Map<String, String> names = applicationNames(deviceId);
        int fromIndex = Math.min(page * size, rows.size());
        int toIndex = Math.min(fromIndex + size + 1, rows.size());
        List<UsageResponse> items = rows.subList(fromIndex, Math.min(fromIndex + size, rows.size())).stream()
                .map(row -> usageResponse(row, names.getOrDefault(row.packageName(), row.packageName()))).toList();
        return new UsagePage(items, page, size, toIndex > fromIndex + size);
    }

    @Transactional(readOnly = true)
    public UsageSummaryResponse summary(long parentId, long deviceId, LocalDate from, LocalDate to, String packageName) {
        validateRange(from, to);
        requireOwned(parentId, deviceId);
        List<DailyAppUsage> rows = usage.findRange(deviceId, from, to, normalizePackage(packageName));
        if (rows.size() > MAX_QUERY_ROWS) throw tooLarge();
        Map<String, String> names = applicationNames(deviceId);
        Map<String, UsageTotals> totals = new HashMap<>();
        for (DailyAppUsage row : rows) {
            UsageTotals current = totals.getOrDefault(row.packageName(), new UsageTotals());
            current.duration = safeAdd(current.duration, row.totalForegroundMillis());
            current.launches = safeAdd(current.launches, row.launchCount());
            totals.put(row.packageName(), current);
        }
        List<UsageSummaryItem> items = totals.entrySet().stream()
                .sorted((left, right) -> {
                    int durationOrder = Long.compare(right.getValue().duration, left.getValue().duration);
                    return durationOrder != 0 ? durationOrder : left.getKey().compareTo(right.getKey());
                })
                .map(entry -> new UsageSummaryItem(entry.getKey(),
                        names.getOrDefault(entry.getKey(), entry.getKey()), entry.getValue().duration,
                        entry.getValue().launches)).toList();
        long duration = 0;
        long launches = 0;
        for (UsageSummaryItem item : items) {
            duration = safeAdd(duration, item.totalForegroundMillis());
            launches = safeAdd(launches, item.launchCount());
        }
        return new UsageSummaryResponse(from, to, duration, launches,
                items.isEmpty() ? null : items.get(0).packageName(), items);
    }

    private void applyDeviceInfo(Device device, DeviceInfoSnapshot info, LocalDateTime now) {
        if (info.totalRamBytes() != null && info.availableRamBytes() != null &&
                info.availableRamBytes() > info.totalRamBytes()) throw invalid("Memory values are inconsistent.");
        if (info.totalStorageBytes() != null && info.availableStorageBytes() != null &&
                info.availableStorageBytes() > info.totalStorageBytes()) throw invalid("Storage values are inconsistent.");
        String abis = info.supportedAbis() == null ? null : String.join(",", info.supportedAbis());
        device.updateInfo(info.manufacturer(), info.brand(), info.model(), info.deviceCodeName(), info.androidVersion(),
                info.sdkInt(), abis, info.availableProcessors(), info.totalRamBytes(), info.availableRamBytes(),
                info.totalStorageBytes(), info.availableStorageBytes(), info.screenWidth(), info.screenHeight(),
                info.isTelevisionMode(), toUtc(info.capturedAt()), now);
    }

    private void applyInventory(Device device, ApplicationInventory inventory, LocalDateTime now) {
        Set<String> packages = new HashSet<>();
        for (ApplicationSnapshot app : inventory.applications()) {
            if (!packages.add(app.packageName())) throw invalid("Duplicate package name in inventory.");
            DeviceApplication row = applications.lockByDeviceAndPackage(device.id(), app.packageName()).orElse(null);
            LocalDateTime firstInstall = epochMillis(app.firstInstallAt());
            LocalDateTime lastUpdate = epochMillis(app.lastUpdateAt());
            boolean system = Boolean.TRUE.equals(app.isSystemApp()) || Boolean.TRUE.equals(app.isUpdatedSystemApp());
            if (row == null) {
                applications.save(new DeviceApplication(device.id(), app.packageName(), app.appName(), app.versionName(),
                        app.versionCode(), system, app.isUpdatedSystemApp(), app.isEnabled(), app.hasTvLauncher(),
                        app.hasStandardLauncher(), firstInstall, lastUpdate, now));
            } else {
                row.observed(app.appName(), app.versionName(), app.versionCode(), system, app.isUpdatedSystemApp(),
                        app.isEnabled(), app.hasTvLauncher(), app.hasStandardLauncher(), firstInstall, lastUpdate, now);
            }
        }
        for (DeviceApplication row : applications.findAllByDeviceId(device.id())) {
            if (row.present() && !packages.contains(row.packageName())) row.absent(now);
        }
        device.inventoryAccepted(toUtc(inventory.capturedAt()), now);
    }

    private void applyUsage(Device device, List<DailyUsageSnapshot> snapshots, LocalDateTime now) {
        Set<String> keys = new HashSet<>();
        for (DailyUsageSnapshot snapshot : snapshots) {
            String key = snapshot.packageName() + "\u0000" + snapshot.usageDate();
            if (!keys.add(key)) throw invalid("Duplicate usage key in request.");
            LocalDateTime source = toUtc(snapshot.sourceUpdatedAt());
            DailyAppUsage row = usage.lockByKey(device.id(), snapshot.packageName(), snapshot.usageDate()).orElse(null);
            if (row == null) {
                usage.save(new DailyAppUsage(device.id(), snapshot.packageName(), snapshot.usageDate(),
                        snapshot.totalForegroundMillis(), snapshot.launchCount(), toUtc(snapshot.lastUsedAt()), source, now));
                continue;
            }
            if (source.isBefore(row.sourceUpdatedAt())) continue;
            if (source.isAfter(row.sourceUpdatedAt()) &&
                    (snapshot.totalForegroundMillis() < row.totalForegroundMillis() ||
                     snapshot.launchCount() < row.launchCount())) continue;
            row.accept(snapshot.totalForegroundMillis(), snapshot.launchCount(), toUtc(snapshot.lastUsedAt()), source, now);
        }
    }

    private Device requireOwned(long parentId, long deviceId) {
        return devices.findByIdAndOwnerIdAndUnpairedAtIsNull(deviceId, parentId).orElseThrow(MonitoringService::notFound);
    }

    private Map<String, String> applicationNames(long deviceId) {
        return applications.findAllByDeviceId(deviceId).stream().collect(Collectors.toMap(
                DeviceApplication::packageName, a -> a.appName() == null || a.appName().isBlank() ? a.packageName() : a.appName(),
                (first, ignored) -> first));
    }

    private static DeviceInfoResponse infoResponse(Device d) {
        List<String> abis = d.supportedAbis() == null || d.supportedAbis().isBlank()
                ? List.of() : List.of(d.supportedAbis().split(","));
        return new DeviceInfoResponse(d.id(), d.deviceName(), d.agentId(), d.manufacturer(), d.brand(), d.model(),
                d.deviceCodeName(), d.androidVersion(), d.sdkInt(), abis, d.availableProcessors(), d.totalRamBytes(),
                d.availableRamBytes(), d.totalStorageBytes(), d.availableStorageBytes(), d.screenWidth(), d.screenHeight(),
                d.televisionMode(), instant(d.lastSeenAt()), instant(d.deviceInfoUpdatedAt()));
    }

    private static ApplicationResponse applicationResponse(DeviceApplication a) {
        return new ApplicationResponse(a.packageName(), a.appName(), a.versionName(), a.versionCode(), a.systemApp(),
                a.updatedSystemApp(), a.enabled(), a.firstInstallInstant(), a.lastUpdateInstant(), a.present(), a.updatedInstant());
    }

    private static UsageResponse usageResponse(DailyAppUsage row, String appName) {
        return new UsageResponse(row.packageName(), appName, row.usageDate(), row.totalForegroundMillis(), row.launchCount(),
                instant(row.lastUsedAt()), instant(row.sourceUpdatedAt()));
    }

    private static LocalDateTime epochMillis(Long value) {
        return value == null ? null : toUtc(Instant.ofEpochMilli(value));
    }

    private static LocalDateTime toUtc(Instant value) {
        return value == null ? null : LocalDateTime.ofInstant(value, ZoneOffset.UTC).truncatedTo(ChronoUnit.MICROS);
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static Instant instant(LocalDateTime value) { return value == null ? null : value.toInstant(ZoneOffset.UTC); }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 30) throw invalid("Usage date range is invalid.");
    }

    private static void requirePage(int page, int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > MAX_PAGE_SIZE) throw invalid("Pagination is invalid.");
    }

    private static String normalizePackage(String value) {
        if (value == null || value.isBlank()) return null;
        if (!value.matches("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+") || value.length() > 255) throw invalid("Package name is invalid.");
        return value;
    }

    private static long safeAdd(long left, long right) {
        try { return Math.addExact(left, right); }
        catch (ArithmeticException overflow) { throw tooLarge(); }
    }

    private static ApiProblem invalidToken() { return new ApiProblem(HttpStatus.UNAUTHORIZED, "unauthorized", "Authentication required or invalid."); }
    private static ApiProblem notFound() { return new ApiProblem(HttpStatus.NOT_FOUND, "device_not_found", "Device not found."); }
    private static ApiProblem invalid(String message) { return new ApiProblem(HttpStatus.BAD_REQUEST, "invalid_request", message); }
    private static ApiProblem tooLarge() { return new ApiProblem(HttpStatus.UNPROCESSABLE_CONTENT, "result_too_large", "The requested usage result is too large."); }

    private static final class UsageTotals {
        long duration;
        long launches;
    }
}
