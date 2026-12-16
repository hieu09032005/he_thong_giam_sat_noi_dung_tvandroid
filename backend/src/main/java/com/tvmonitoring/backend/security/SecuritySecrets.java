package com.tvmonitoring.backend.security;

import java.util.Arrays;
import java.util.Base64;

public class SecuritySecrets {
    private final byte[] jwt;
    private final byte[] pairing;

    public SecuritySecrets(String jwtSecret, String pairingSecret) {
        jwt = decode(jwtSecret, "JWT_SECRET");
        pairing = decode(pairingSecret, "PAIRING_SECRET");
        if (Arrays.equals(jwt, pairing)) {
            throw new IllegalStateException("JWT_SECRET and PAIRING_SECRET must be different");
        }
    }

    byte[] jwt() { return jwt.clone(); }
    byte[] pairing() { return pairing.clone(); }

    private static byte[] decode(String encoded, String name) {
        byte[] value;
        try {
            value = Base64.getDecoder().decode(encoded == null ? "" : encoded);
        } catch (IllegalArgumentException invalid) {
            throw invalidSecret(name);
        }
        var distinct = new boolean[256];
        int unique = 0;
        for (byte part : value) {
            if (!distinct[part & 255]) {
                distinct[part & 255] = true;
                unique++;
            }
        }
        if (value.length < 32 || value.length > 128 || unique < 16) {
            throw invalidSecret(name);
        }
        return value;
    }

    private static IllegalStateException invalidSecret(String name) {
        return new IllegalStateException(name + " must contain 32 to 128 cryptographically random Base64-encoded bytes");
    }
}
