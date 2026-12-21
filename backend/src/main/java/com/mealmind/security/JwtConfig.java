package com.mealmind.security;

import com.nimbusds.jose.jwk.source.ImmutableSecret;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.oauth2.core.DelegatingOAuth2TokenValidator;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.JwtClaimNames;
import org.springframework.security.oauth2.jwt.JwtClaimValidator;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtValidators;
import org.springframework.security.oauth2.jwt.NimbusJwtDecoder;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import javax.crypto.SecretKey;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;

/**
 * Signs and checks login tokens with one shared secret (HS256). A symmetric key is enough because the same application
 * issues and verifies them; a second verifier would be the reason to move to a key pair.
 */
@Configuration
public class JwtConfig {

    /** HS256 needs a key at least as long as its 256-bit hash (RFC 7518, 3.2). */
    private static final int MIN_SECRET_BYTES = 32;

    @Bean
    JwtEncoder jwtEncoder(@Value("${mealmind.auth.jwt-secret:}") String secret) {
        return new NimbusJwtEncoder(new ImmutableSecret<>(key(secret)));
    }

    /** Accepts only HS256 (never the algorithm a token asks for), our issuer, an unexpired token, a numeric user id. */
    @Bean
    JwtDecoder jwtDecoder(@Value("${mealmind.auth.jwt-secret:}") String secret) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(key(secret)).macAlgorithm(MacAlgorithm.HS256).build();
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(AccessTokenService.ISSUER),
                new JwtClaimValidator<String>(JwtClaimNames.SUB, JwtConfig::isUserId)));
        return decoder;
    }

    /** Fails the startup when the secret is missing or weak. The message never contains the value. */
    private static SecretKey key(String secret) {
        byte[] bytes = secret.trim().getBytes(StandardCharsets.UTF_8);
        if (bytes.length < MIN_SECRET_BYTES) {
            throw new IllegalStateException("MEALMIND_JWT_SECRET is missing or too short: set it to a random value of"
                    + " at least " + MIN_SECRET_BYTES + " bytes (see docs/security.md)");
        }
        return new SecretKeySpec(bytes, "HmacSHA256");
    }

    private static boolean isUserId(String subject) {
        return subject != null && subject.matches("[1-9]\\d{0,17}");
    }
}
