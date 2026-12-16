package com.tvmonitoring.backend.security;

import java.time.Clock;
import java.time.Duration;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwtIssuerValidator;
import org.springframework.security.oauth2.jwt.JwtTimestampValidator;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;
import org.springframework.stereotype.Component;

@Component
public class ParentJwt {
    public static final long LIFETIME_SECONDS = 86_400;
    private static final String ISSUER = "tvmonitoring-backend";
    private static final String PURPOSE = "parent-access";

    private final NimbusJwtEncoder encoder;
    private final NimbusJwtDecoder decoder;
    private final Clock clock;

    public ParentJwt(SecuritySecrets secrets, Clock clock) {
        this.clock = clock;
        var key = new SecretKeySpec(secrets.jwt(), "HmacSHA256");
        encoder = NimbusJwtEncoder.withSecretKey(key).algorithm(MacAlgorithm.HS256).build();
        decoder = NimbusJwtDecoder.withSecretKey(key).macAlgorithm(MacAlgorithm.HS256).build();
        var timestamps = new JwtTimestampValidator(Duration.ZERO);
        timestamps.setClock(clock);
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(timestamps,
                new JwtIssuerValidator(ISSUER),
                new JwtClaimValidator<String>("purpose", PURPOSE::equals)));
    }

    public String issue(long parentId) {
        var now = clock.instant();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(Long.toString(parentId))
                .issuedAt(now).expiresAt(now.plusSeconds(LIFETIME_SECONDS))
                .claim("purpose", PURPOSE).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    public long authenticate(String token) {
        var jwt = decoder.decode(token);
        if (jwt.getExpiresAt() == null || !clock.instant().isBefore(jwt.getExpiresAt())) {
            throw new JwtException("Invalid parent token");
        }
        try {
            long id = Long.parseLong(jwt.getSubject());
            if (id > 0) return id;
        } catch (NumberFormatException invalid) {
            throw new JwtException("Invalid parent token");
        }
        throw new JwtException("Invalid parent token");
    }
}
