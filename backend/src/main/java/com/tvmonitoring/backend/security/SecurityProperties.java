package com.tvmonitoring.backend.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

@ConfigurationProperties("tvmonitoring.security")
public record SecurityProperties(String jwtSecret, String pairingSecret) {
    @Override
    public String toString() { return "SecurityProperties[redacted]"; }
}
