package com.tvmonitoring.backend.dto;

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

public final class PolicyPayloads {
    private PolicyPayloads() {}
    private static final String PACKAGE = "[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)+";

    public record CreatePolicyRequest(
            @NotBlank @Size(max = 255) @Pattern(regexp = PACKAGE) String packageName,
            @NotBlank @Size(max = 32) String policyType,
            @Min(1) @Max(1440) Integer dailyLimitMinutes,
            @NotNull Boolean enabled) {
        @AssertTrue(message = "Policy type and daily limit are inconsistent")
        public boolean validCombination() {
            return "DAILY_TIME_LIMIT".equals(policyType) ? dailyLimitMinutes != null
                    : "ALWAYS_RESTRICTED".equals(policyType) && dailyLimitMinutes == null;
        }
    }

    public record UpdatePolicyRequest(
            @NotBlank @Size(max = 32) String policyType,
            @Min(1) @Max(1440) Integer dailyLimitMinutes,
            @NotNull Boolean enabled,
            @NotNull @PositiveOrZero Long expectedVersion) {
        @AssertTrue(message = "Policy type and daily limit are inconsistent")
        public boolean validCombination() {
            return "DAILY_TIME_LIMIT".equals(policyType) ? dailyLimitMinutes != null
                    : "ALWAYS_RESTRICTED".equals(policyType) && dailyLimitMinutes == null;
        }
    }

    public record PolicyResponse(long id, long deviceId, String packageName, String policyType,
            Integer dailyLimitMinutes, boolean enabled, long version, long policyRevision,
            Instant createdAt, Instant updatedAt) {}

    public record PolicyPage(List<PolicyResponse> items, int page, int size, boolean hasNext,
            long policyRevision) {}

    public record PolicySyncResponse(long policyRevision, boolean policiesChanged,
            List<PolicyResponse> policies) {}

    public record ViolationResponse(long id, String eventId, String packageName, String appName,
            String violationType, Long policyId, long policyVersion, LocalDate usageDate,
            long observedUsageMillis, Integer dailyLimitMinutes, Instant occurredAt,
            Instant receivedAt) {}

    public record ViolationPage(List<ViolationResponse> items, int page, int size, boolean hasNext) {}
}
