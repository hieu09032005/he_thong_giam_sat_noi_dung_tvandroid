package com.tvmonitoring.backend.dto;

import jakarta.validation.Valid;
import jakarta.validation.constraints.AssertTrue;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.PositiveOrZero;
import jakarta.validation.constraints.Size;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

public final class MonitoringPayloads {
    private MonitoringPayloads() {}

    private static final String PACKAGE = "[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+";

    public record PolicyMutation(@NotNull java.util.UUID mutationId,
            @NotNull @Pattern(regexp = "CREATE|UPDATE|DELETE") String operation,
            @NotBlank @Size(max = 255) @Pattern(regexp = PACKAGE) String packageName,
            @NotNull @PositiveOrZero Long expectedVersion,
            @NotNull @PositiveOrZero Long baseRevision,
            @Size(max = 32) String policyType, @Min(1) @Max(1440) Integer dailyLimitMinutes, Boolean enabled) {}

    public record SyncRequest(
            @Valid PolicyMutation policyMutation,
            @Valid DeviceInfoSnapshot deviceInfo,
            @Valid ApplicationInventory applicationInventory,
            @Size(max = 500) List<@Valid DailyUsageSnapshot> dailyUsage,
            @PositiveOrZero Long knownPolicyRevision,
            @Size(max = 100) List<@Valid PolicyViolationSnapshot> policyViolations) {
        @AssertTrue(message = "At least one synchronization section is required")
        public boolean hasSection() {
            return policyMutation != null || deviceInfo != null || applicationInventory != null || dailyUsage != null
                    || knownPolicyRevision != null || policyViolations != null;
        }
    }

    public record PolicyViolationSnapshot(
            @NotBlank @Size(max = 255) String deduplicationKey,
            @NotBlank @Size(max = 255) @Pattern(regexp = PACKAGE) String packageName,
            @PositiveOrZero Long policyRevision,
            @NotBlank @Size(max = 32) String violationType,
            @NotNull LocalDate usageDate,
            @NotNull @PositiveOrZero @Max(9_223_372_036_854_775_000L) Long usedMillis,
            @PositiveOrZero @Max(86_400_000L) Long limitMillis,
            @NotNull @PositiveOrZero Long detectedAt) {}

    public record DeviceInfoSnapshot(
            @NotNull Instant capturedAt,
            @Size(max = 100) String manufacturer,
            @Size(max = 100) String brand,
            @Size(max = 150) String model,
            @Size(max = 100) String deviceCodeName,
            @Size(max = 50) String androidVersion,
            @Min(1) @Max(1000) Integer sdkInt,
            @Size(max = 8) List<@NotBlank @Size(max = 32) String> supportedAbis,
            @Min(1) @Max(1024) Integer availableProcessors,
            @PositiveOrZero Long totalRamBytes,
            @PositiveOrZero Long availableRamBytes,
            @PositiveOrZero Long totalStorageBytes,
            @PositiveOrZero Long availableStorageBytes,
            @Min(1) @Max(100000) Integer screenWidth,
            @Min(1) @Max(100000) Integer screenHeight,
            Boolean isTelevisionMode) {}

    public record ApplicationInventory(
            @NotNull Instant capturedAt,
            @NotNull @Size(max = 500) List<@Valid ApplicationSnapshot> applications) {}

    public record ApplicationSnapshot(
            @NotBlank @Size(max = 255) @Pattern(regexp = PACKAGE) String packageName,
            @Size(max = 255) String appName,
            @Size(max = 255) String versionName,
            @PositiveOrZero Long versionCode,
            Boolean isSystemApp,
            Boolean isUpdatedSystemApp,
            Boolean isEnabled,
            @PositiveOrZero Long firstInstallAt,
            @PositiveOrZero Long lastUpdateAt,
            Boolean hasTvLauncher,
            Boolean hasStandardLauncher) {}

    public record DailyUsageSnapshot(
            @NotBlank @Size(max = 255) @Pattern(regexp = PACKAGE) String packageName,
            @NotNull LocalDate usageDate,
            @NotNull @PositiveOrZero @Max(9_223_372_036_854_775_000L) Long totalForegroundMillis,
            @NotNull @PositiveOrZero @Max(9_223_372_036_854_775_000L) Long launchCount,
            Instant lastUsedAt,
            @NotNull Instant sourceUpdatedAt) {}

    public record SyncResponse(String status, long deviceId, Instant serverTime, long policyRevision,
            java.util.UUID acknowledgedMutationId, boolean policiesChanged, List<com.tvmonitoring.backend.dto.PolicyPayloads.PolicyResponse> policies) {}

    public record DeviceInfoResponse(long deviceId, String deviceName, String agentId,
            String manufacturer, String brand, String model, String deviceCodeName,
            String androidVersion, Integer sdkInt, List<String> supportedAbis,
            Integer availableProcessors, Long totalRamBytes, Long availableRamBytes,
            Long totalStorageBytes, Long availableStorageBytes, Integer screenWidth,
            Integer screenHeight, Boolean isTelevisionMode, Instant lastSeenAt,
            Instant deviceInfoUpdatedAt) {}

    public record ApplicationResponse(String packageName, String appName, String versionName,
            Long versionCode, Boolean isSystemApp, Boolean isUpdatedSystemApp, Boolean isEnabled,
            Instant firstInstallAt, Instant lastUpdateAt, boolean isPresent, Instant updatedAt) {}

    public record ApplicationPage(List<ApplicationResponse> items, int page, int size, boolean hasNext) {}

    public record UsageResponse(String packageName, String appName, LocalDate usageDate,
            long totalForegroundMillis, long launchCount, Instant lastUsedAt, Instant sourceUpdatedAt) {}

    public record UsagePage(List<UsageResponse> items, int page, int size, boolean hasNext) {}

    public record UsageSummaryResponse(LocalDate from, LocalDate to, long totalObservedForegroundMillis,
            long totalObservedLaunchCount, String mostUsedPackageName, List<UsageSummaryItem> applications) {}

    public record UsageSummaryItem(String packageName, String appName, long totalForegroundMillis,
            long launchCount) {}
}
