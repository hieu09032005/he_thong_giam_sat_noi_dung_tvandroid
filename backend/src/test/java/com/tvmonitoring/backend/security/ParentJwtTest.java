package com.tvmonitoring.backend.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import javax.crypto.spec.SecretKeySpec;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

class ParentJwtTest {
    private final Instant now = Instant.parse("2026-12-17T00:00:00Z");
    private final Clock clock = Clock.fixed(now, ZoneOffset.UTC);
    private final SecuritySecrets secrets = new SecuritySecrets(secret(), secret());
    private final ParentJwt tokens = new ParentJwt(secrets, clock);

    @Test void validTokenUsesTheStableParentId() {
        assertEquals(42, tokens.authenticate(tokens.issue(42L)));
    }

    @Test void rejectsOtherSignature() {
        var other = new ParentJwt(new SecuritySecrets(secret(), secret()), clock);
        assertThrows(JwtException.class, () -> tokens.authenticate(other.issue(42)));
    }

    @Test void rejectsExpiredAndMissingExpiration() {
        assertThrows(JwtException.class, () -> tokens.authenticate(signed("tvmonitoring-backend", "parent-access", now)));
        assertThrows(JwtException.class, () -> tokens.authenticate(signed("tvmonitoring-backend", "parent-access", null)));
    }

    @Test void rejectsWrongIssuerOrPurpose() {
        assertThrows(JwtException.class, () -> tokens.authenticate(signed("another-service", "parent-access", now.plusSeconds(10))));
        assertThrows(JwtException.class, () -> tokens.authenticate(signed("tvmonitoring-backend", "device", now.plusSeconds(10))));
    }

    @Test void rejectsMissingWeakOrSharedSecrets() {
        assertThrows(IllegalStateException.class, () -> new SecuritySecrets("", secret()));
        assertThrows(IllegalStateException.class, () -> new SecuritySecrets(Base64.getEncoder().encodeToString(new byte[32]), secret()));
        String shared = secret();
        assertThrows(IllegalStateException.class, () -> new SecuritySecrets(shared, shared));
    }

    private String signed(String issuer, String purpose, Instant expiry) {
        var key = new SecretKeySpec(secrets.jwt(), "HmacSHA256");
        var encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        var claims = JwtClaimsSet.builder().issuer(issuer).subject("42").issuedAt(now.minusSeconds(60)).claim("purpose", purpose);
        if (expiry != null) claims.expiresAt(expiry);
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims.build())).getTokenValue();
    }

    static String secret() {
        byte[] bytes = new byte[32];
        new SecureRandom().nextBytes(bytes);
        return Base64.getEncoder().encodeToString(bytes);
    }
}
