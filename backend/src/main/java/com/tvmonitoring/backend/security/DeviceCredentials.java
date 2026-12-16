package com.tvmonitoring.backend.security;

import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;
import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.stereotype.Component;

@Component
public class DeviceCredentials {
    private static final Pattern TOKEN = Pattern.compile("dev_[A-Za-z0-9_-]{43}");

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec pairingKey;

    public DeviceCredentials(SecuritySecrets secrets) {
        pairingKey = new SecretKeySpec(secrets.pairing(), "HmacSHA256");
    }

    public String newPairingCode() {
        return String.format(Locale.ROOT, "%06d", random.nextInt(1_000_000));
    }

    public String codeHash(String code) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(pairingKey);
            return HexFormat.of().formatHex(mac.doFinal(code.getBytes(StandardCharsets.US_ASCII)));
        } catch (GeneralSecurityException failure) {
            throw new IllegalStateException("Pairing protection unavailable", failure);
        }
    }

    public String newDeviceToken() {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        return "dev_" + Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
    }

    public static boolean isDeviceToken(String token) {
        return TOKEN.matcher(token).matches();
    }

    public String tokenHash(String token) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.US_ASCII)));
        } catch (NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Device token protection unavailable", failure);
        }
    }
}
