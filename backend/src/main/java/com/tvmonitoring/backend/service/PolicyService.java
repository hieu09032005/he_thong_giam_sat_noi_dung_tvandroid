package com.tvmonitoring.backend.service;

import com.tvmonitoring.backend.controller.ApiProblem;
import com.tvmonitoring.backend.dto.MonitoringPayloads.PolicyViolationSnapshot;
import com.tvmonitoring.backend.dto.PolicyPayloads.CreatePolicyRequest;
import com.tvmonitoring.backend.dto.PolicyPayloads.PolicyPage;
import com.tvmonitoring.backend.dto.PolicyPayloads.PolicyResponse;
import com.tvmonitoring.backend.dto.PolicyPayloads.PolicySyncResponse;
import com.tvmonitoring.backend.dto.PolicyPayloads.UpdatePolicyRequest;
import com.tvmonitoring.backend.dto.PolicyPayloads.ViolationPage;
import com.tvmonitoring.backend.dto.PolicyPayloads.ViolationResponse;
import com.tvmonitoring.backend.entity.AppPolicy;
import com.tvmonitoring.backend.entity.Device;
import com.tvmonitoring.backend.entity.PolicyViolation;
import com.tvmonitoring.backend.repository.AppPolicyRepository;
import com.tvmonitoring.backend.repository.DeviceApplicationRepository;
import com.tvmonitoring.backend.repository.DeviceRepository;
import com.tvmonitoring.backend.repository.PolicyViolationRepository;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class PolicyService {
    public static final int MAX_POLICIES = 500;
    private static final int MAX_PAGE_SIZE = 100;
    private static final Set<String> POLICY_TYPES = Set.of("DAILY_TIME_LIMIT", "ALWAYS_RESTRICTED");
    private static final Set<String> VIOLATION_TYPES = Set.of("LIMIT_REACHED", "RESTRICTED");
    private static final Set<String> PROTECTED_PACKAGES = Set.of(
            "android", "com.android.systemui", "com.android.settings", "com.android.tv.settings",
            "com.android.permissioncontroller", "com.google.android.permissioncontroller",
            "com.tvmonitoring.agent");
    private static final String PACKAGE = "[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+";

    private final DeviceRepository devices;
    private final AppPolicyRepository policies;
    private final PolicyViolationRepository violations;
    private final DeviceApplicationRepository applications;
    private final Clock clock;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public PolicyService(DeviceRepository devices, AppPolicyRepository policies,
            PolicyViolationRepository violations, DeviceApplicationRepository applications, Clock clock, org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.devices = devices;
        this.policies = policies;
        this.violations = violations;
        this.applications = applications;
        this.clock = clock;
    }

    @Transactional(readOnly = true)
    public PolicyPage list(long parentId, long deviceId, int page, int size) {
        requirePage(page, size);
        Device device = owned(parentId, deviceId);
        var result = policies.findByDeviceIdAndDeletedAtIsNullOrderByPackageNameAscIdAsc(
                deviceId, PageRequest.of(page, size));
        return new PolicyPage(result.getContent().stream().map(p -> response(p, device.policyRevision())).toList(),
                page, size, result.hasNext(), device.policyRevision());
    }

    @Transactional
    public PolicyResponse create(long parentId, long deviceId, CreatePolicyRequest request) {
        Device device = devices.lockOwned(deviceId, parentId).orElseThrow(PolicyService::notFound);
        String type = validateType(request.policyType());
        Integer limit = validateLimit(type, request.dailyLimitMinutes());
        validatePackage(request.packageName());
        rejectProtected(request.packageName());
        if (!applications.existsByDeviceIdAndPackageNameAndPresentTrue(deviceId, request.packageName())) {
            throw invalid("A policy requires an application present in the latest inventory.");
        }
        LocalDateTime now = now();
        AppPolicy policy = policies.lockByDeviceAndPackage(deviceId, request.packageName()).orElse(null);
        long version;
        if (policy != null && !policy.deleted()) throw conflict("An active policy already exists for this package.");
        if (policy == null) {
            if (policies.countByDeviceIdAndDeletedAtIsNull(deviceId) >= MAX_POLICIES) {
                throw tooMany("The device policy limit has been reached.");
            }
            version = 1;
            policy = new AppPolicy(deviceId, request.packageName(), type, limit, request.enabled(), version, now);
            policies.save(policy);
        } else {
            version = next(policy.version());
            policy.update(type, limit, request.enabled(), version, now);
        }
        long revision = device.incrementPolicyRevision();
        device.seen(now);
        return response(policy, revision);
    }

    @Transactional(readOnly = true)
    public PolicyResponse get(long parentId, long deviceId, long policyId) {
        Device device = owned(parentId, deviceId);
        return policies.findByIdAndDeviceIdAndDeletedAtIsNull(policyId, deviceId)
                .map(p -> response(p, device.policyRevision())).orElseThrow(PolicyService::notFound);
    }

    @Transactional
    public PolicyResponse update(long parentId, long deviceId, long policyId, UpdatePolicyRequest request) {
        Device device = devices.lockOwned(deviceId, parentId).orElseThrow(PolicyService::notFound);
        AppPolicy policy = policies.lockByIdAndDevice(policyId, deviceId).filter(p -> !p.deleted())
                .orElseThrow(PolicyService::notFound);
        if (policy.version() != request.expectedVersion()) throw conflict("Policy version conflict.");
        String type = validateType(request.policyType());
        Integer limit = validateLimit(type, request.dailyLimitMinutes());
        if (policy.policyType().equals(type) && equal(policy.dailyLimitMinutes(), limit)
                && policy.enabled() == request.enabled()) {
            return response(policy, device.policyRevision());
        }
        LocalDateTime now = now();
        policy.update(type, limit, request.enabled(), next(policy.version()), now);
        long revision = device.incrementPolicyRevision();
        device.seen(now);
        return response(policy, revision);
    }

    @Transactional
    public void delete(long parentId, long deviceId, long policyId, Long expectedVersion) {
        Device device = devices.lockOwned(deviceId, parentId).orElseThrow(PolicyService::notFound);
        AppPolicy policy = policies.lockByIdAndDevice(policyId, deviceId).filter(p -> !p.deleted())
                .orElseThrow(PolicyService::notFound);
        if (expectedVersion != null && policy.version() != expectedVersion) throw conflict("Policy version conflict.");
        LocalDateTime now = now();
        policy.softDelete(next(policy.version()), now);
        device.incrementPolicyRevision();
        device.seen(now);
    }

    // MonitoringService has locked the authenticated device and its active token.
    void mutate(Device device, com.tvmonitoring.backend.dto.MonitoringPayloads.PolicyMutation m) {
        long id = device.id();
        String key = m.mutationId().toString();
        validatePackage(m.packageName());
        rejectProtected(m.packageName());
        boolean deleting = "DELETE".equals(m.operation());
        if (!deleting && (m.enabled() == null || !POLICY_TYPES.contains(
                m.policyType() == null ? "" : m.policyType()))) throw invalid("Invalid mutation.");
        if (deleting && (m.policyType() != null || m.enabled() != null || m.dailyLimitMinutes() != null))
            throw invalid("Unexpected delete fields.");
        String payload = String.join("|", m.operation(), m.packageName(), m.expectedVersion().toString(),
                m.baseRevision().toString(), String.valueOf(m.policyType()), String.valueOf(m.dailyLimitMinutes()),
                String.valueOf(m.enabled()));
        var prior = jdbc.queryForList("SELECT payload FROM policy_mutations WHERE device_id=? AND mutation_id=?",
                String.class, id, key);
        if (!prior.isEmpty()) {
            if (!prior.getFirst().equals(payload)) throw conflict("Mutation ID reused.");
            return;
        }
        var rule = policies.lockByDeviceAndPackage(id, m.packageName()).orElse(null);
        if ("CREATE".equals(m.operation())) {
            // Recreating a tombstone requires explicit knowledge of current server state.
            if (m.expectedVersion() != 0 || (rule != null && (!rule.deleted()
                    || m.baseRevision() != device.policyRevision()))) throw conflict("Policy changed.");
            create(device.ownerId(), id, new CreatePolicyRequest(m.packageName(), m.policyType(),
                    m.dailyLimitMinutes(), m.enabled()));
        } else {
            if (rule == null || rule.deleted() || rule.version() != m.expectedVersion()
                    || !rule.packageName().equals(m.packageName())) throw conflict("Policy changed.");
            if (deleting) delete(device.ownerId(), id, rule.id(), m.expectedVersion());
            else update(device.ownerId(), id, rule.id(), new UpdatePolicyRequest(m.policyType(),
                    m.dailyLimitMinutes(), m.enabled(), m.expectedVersion()));
        }
        jdbc.update("INSERT INTO policy_mutations(device_id, mutation_id, payload) VALUES (?,?,?)", id, key, payload);
    }

    /** Called from MonitoringService while the active device row is already locked. */
    public PolicySyncResponse synchronize(Device device, Long knownRevision,
            List<PolicyViolationSnapshot> snapshots, LocalDateTime receivedAt) {
        if (snapshots != null) {
            for (PolicyViolationSnapshot snapshot : snapshots) record(device, snapshot, receivedAt);
        }
        boolean changed = knownRevision == null || knownRevision.longValue() != device.policyRevision();
        List<PolicyResponse> current = changed
                ? policies.findAllByDeviceIdAndDeletedAtIsNullOrderByPackageNameAscIdAsc(device.id()).stream()
                    .map(p -> response(p, device.policyRevision())).toList()
                : null;
        return new PolicySyncResponse(device.policyRevision(), changed, current);
    }

    @Transactional(readOnly = true)
    public ViolationPage violations(long parentId, long deviceId, LocalDate from, LocalDate to,
            String packageName, String violationType, int page, int size) {
        validateRange(from, to);
        requirePage(page, size);
        owned(parentId, deviceId);
        if (packageName != null) { validatePackage(packageName); }
        if (violationType != null && !VIOLATION_TYPES.contains(violationType)) throw invalid("Violation type is invalid.");
        var pageable = PageRequest.of(page, size);
        var result = packageName == null && violationType == null
                ? violations.findByDeviceIdAndUsageDateBetweenOrderByOccurredAtDescIdDesc(deviceId, from, to, pageable)
                : packageName != null && violationType == null
                    ? violations.findByDeviceIdAndPackageNameAndUsageDateBetweenOrderByOccurredAtDescIdDesc(deviceId, packageName, from, to, pageable)
                    : packageName == null
                        ? violations.findByDeviceIdAndViolationTypeAndUsageDateBetweenOrderByOccurredAtDescIdDesc(deviceId, violationType, from, to, pageable)
                        : violations.findByDeviceIdAndPackageNameAndViolationTypeAndUsageDateBetweenOrderByOccurredAtDescIdDesc(deviceId, packageName, violationType, from, to, pageable);
        return new ViolationPage(result.getContent().stream().map(this::violationResponse).toList(), page, size, result.hasNext());
    }

    private void record(Device device, PolicyViolationSnapshot snapshot, LocalDateTime receivedAt) {
        validatePackage(snapshot.packageName());
        if (!VIOLATION_TYPES.contains(snapshot.violationType())) throw invalid("Violation type is invalid.");
        if (snapshot.policyRevision() == null) throw invalid("Policy revision is required.");
        Integer limitMinutes = minutesFromMillis(snapshot.limitMillis());
        if ("LIMIT_REACHED".equals(snapshot.violationType()) && limitMinutes == null) {
            throw invalid("Daily limit is required for LIMIT_REACHED.");
        }
        if ("RESTRICTED".equals(snapshot.violationType()) && snapshot.limitMillis() != null) {
            throw invalid("Restricted violations cannot contain a daily limit.");
        }
        LocalDateTime occurred = Instant.ofEpochMilli(snapshot.detectedAt()).atOffset(ZoneOffset.UTC)
                .toLocalDateTime().truncatedTo(ChronoUnit.MICROS);
        PolicyViolation existing = violations.findByDeviceIdAndEventId(device.id(), snapshot.deduplicationKey()).orElse(null);
        if (existing != null) {
            if (!same(existing, snapshot, occurred)) throw conflict("Violation event conflicts with an existing event.");
            return;
        }
        Long policyId = policies.findHistorical(device.id(), snapshot.packageName(), snapshot.policyRevision())
                .map(AppPolicy::id).orElse(null);
        violations.save(new PolicyViolation(device.id(), policyId, snapshot.policyRevision(), snapshot.packageName(),
                snapshot.violationType(), snapshot.usageDate(), snapshot.usedMillis(), limitMinutes,
                snapshot.deduplicationKey(), occurred, receivedAt));
    }

    private static boolean same(PolicyViolation existing, PolicyViolationSnapshot incoming, LocalDateTime occurred) {
        return existing.policyVersion() == incoming.policyRevision() && existing.packageName().equals(incoming.packageName())
                && existing.violationType().equals(incoming.violationType()) && existing.usageDate().equals(incoming.usageDate())
                && existing.observedUsageMillis() == incoming.usedMillis()
                && equal(existing.dailyLimitMinutes(), minutesFromMillis(incoming.limitMillis())) && existing.occurredAt().equals(occurred);
    }

    private static Integer minutesFromMillis(Long millis) {
        if (millis == null) return null;
        if (millis < 60_000L || millis > 86_400_000L || millis % 60_000L != 0) {
            throw invalid("limitMillis must be a whole number of minutes between 60000 and 86400000.");
        }
        return Math.toIntExact(millis / 60_000L);
    }

    private ViolationResponse violationResponse(PolicyViolation v) {
        return new ViolationResponse(v.id(), v.eventId(), v.packageName(), v.packageName(), v.violationType(),
                v.policyId(), v.policyVersion(), v.usageDate(), v.observedUsageMillis(), v.dailyLimitMinutes(),
                instant(v.occurredAt()), instant(v.receivedAt()));
    }

    private Device owned(long parentId, long deviceId) {
        return devices.findByIdAndOwnerIdAndUnpairedAtIsNull(deviceId, parentId).orElseThrow(PolicyService::notFound);
    }

    private static PolicyResponse response(AppPolicy p, long revision) {
        return new PolicyResponse(p.id(), p.deviceId(), p.packageName(), p.policyType(), p.dailyLimitMinutes(),
                p.enabled(), p.version(), revision, instant(p.createdAt()), instant(p.updatedAt()));
    }

    private static String validateType(String type) {
        if (!POLICY_TYPES.contains(type)) throw invalid("Policy type is invalid.");
        return type;
    }

    private static Integer validateLimit(String type, Integer limit) {
        if ("DAILY_TIME_LIMIT".equals(type) && (limit == null || limit < 1 || limit > 1440)) {
            throw invalid("Daily limit must be between 1 and 1440 minutes.");
        }
        if ("ALWAYS_RESTRICTED".equals(type) && limit != null) throw invalid("Always restricted has no daily limit.");
        return limit;
    }

    private static void validatePackage(String packageName) {
        if (packageName == null || packageName.length() > 255 || !packageName.matches(PACKAGE)) {
            throw invalid("Package name is invalid.");
        }
    }

    private static void rejectProtected(String packageName) {
        if (PROTECTED_PACKAGES.contains(packageName)) throw invalid("Protected package cannot be restricted.");
    }

    private static void requirePage(int page, int size) {
        if (page < 0 || page > 100_000 || size < 1 || size > MAX_PAGE_SIZE) throw invalid("Pagination is invalid.");
    }

    private static void validateRange(LocalDate from, LocalDate to) {
        if (from == null || to == null || to.isBefore(from) || ChronoUnit.DAYS.between(from, to) > 30) {
            throw invalid("Violation date range is invalid.");
        }
    }

    private static long next(long value) {
        if (value == Long.MAX_VALUE) throw conflict("Policy version overflow.");
        return value + 1;
    }

    private LocalDateTime now() { return LocalDateTime.now(clock).truncatedTo(ChronoUnit.MICROS); }
    private static Instant instant(LocalDateTime value) { return value.toInstant(ZoneOffset.UTC); }
    private static boolean equal(Object left, Object right) { return left == null ? right == null : left.equals(right); }
    private static ApiProblem invalid(String message) { return new ApiProblem(HttpStatus.BAD_REQUEST, "invalid_request", message); }
    private static ApiProblem conflict(String message) { return new ApiProblem(HttpStatus.CONFLICT, "conflict", message); }
    private static ApiProblem notFound() { return new ApiProblem(HttpStatus.NOT_FOUND, "device_not_found", "Device or policy not found."); }
    private static ApiProblem tooMany(String message) { return new ApiProblem(HttpStatus.UNPROCESSABLE_CONTENT, "policy_limit", message); }
}
