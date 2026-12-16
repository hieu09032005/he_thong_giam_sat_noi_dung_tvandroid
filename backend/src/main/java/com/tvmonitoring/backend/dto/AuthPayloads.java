package com.tvmonitoring.backend.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;
import java.time.Instant;

public final class AuthPayloads {
    private AuthPayloads() {}

    public record Registration(
            @NotBlank @Email @Size(max = 254) String email,
            @NotBlank @Size(min = 8, max = 72) String password,
            @NotBlank @Size(max = 100) String displayName) {
        @Override public String toString() { return "Registration[redacted]"; }
    }

    public record Login(@NotBlank @Size(max = 254) String email, @NotNull @Size(max = 1024) String password) {
        @Override public String toString() { return "Login[redacted]"; }
    }

    public record ParentProfile(long id, String email, String displayName, Instant createdAt, Instant updatedAt) {}

    public record AccessToken(String accessToken, String tokenType, long expiresIn) {
        @Override public String toString() { return "AccessToken[redacted]"; }
    }
}
