package com.tvmonitoring.backend.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class DevicePayloads {
    private DevicePayloads() {}

    public record PairingCodeResponse(String pairingCode, Instant expiresAt) {
        @Override public String toString() { return "PairingCodeResponse[redacted]"; }
    }

    public record PairRequest(
            @NotBlank @Pattern(regexp = "[0-9]{6}") String pairingCode,
            @NotBlank @Pattern(regexp = "[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-4[0-9a-fA-F]{3}-[89aAbB][0-9a-fA-F]{3}-[0-9a-fA-F]{12}") String agentId,
            @NotBlank @Size(max = 100) String deviceName) {
        @Override public String toString() { return "PairRequest[redacted]"; }
    }

    public record PairResponse(long deviceId, String agentId, String deviceToken, String tokenType) {
        @Override public String toString() { return "PairResponse[redacted]"; }
    }

    public record DeviceProfile(long id, String agentId, String deviceName, Instant pairedAt,
            Instant lastSeenAt, Instant createdAt, Instant updatedAt) {}
}
