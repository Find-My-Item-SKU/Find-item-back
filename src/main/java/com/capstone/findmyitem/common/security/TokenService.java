package com.capstone.findmyitem.common.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.stereotype.Component;

@Component
public class TokenService {
    private static final String ISSUER = "find-my-item";
    private final SecretKey key;
    private final long lifetime;
    private final JwtEncoder encoder;

    public TokenService(@Value("${AUTH_JWT_SECRET:}") String secret,
                        @Value("${AUTH_TOKEN_EXPIRATION_SECONDS:3600}") long lifetime,
                        Environment env) {
        if (secret.isBlank() && env.matchesProfiles("local", "test")) {
            byte[] random = new byte[32];
            new java.security.SecureRandom().nextBytes(random);
            key = new SecretKeySpec(random, "HmacSHA256");
        } else {
            byte[] bytes = secret.getBytes(StandardCharsets.UTF_8);
            if (secret.isBlank() || bytes.length < 32) {
                throw new IllegalArgumentException("AUTH_JWT_SECRET must be at least 32 bytes");
            }
            key = new SecretKeySpec(bytes, "HmacSHA256");
        }
        if (lifetime <= 0) throw new IllegalArgumentException("Invalid token lifetime");
        this.lifetime = lifetime;
        encoder = new NimbusJwtEncoder(new ImmutableSecret<>(key));
    }

    @Bean
    JwtDecoder decoder() {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key).build();
        decoder.setJwtValidator(JwtValidators.createDefaultWithIssuer(ISSUER));
        return decoder;
    }

    public String issue(Long id) {
        Instant now = Instant.now();
        var claims = JwtClaimsSet.builder().issuer(ISSUER).subject(id.toString())
                .id(java.util.UUID.randomUUID().toString())
                .issuedAt(now).expiresAt(now.plusSeconds(lifetime)).build();
        var header = JwsHeader.with(MacAlgorithm.HS256).build();
        return encoder.encode(JwtEncoderParameters.from(header, claims)).getTokenValue();
    }
}
