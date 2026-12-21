package com.mealmind.security;

import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.JwtException;
import org.springframework.security.oauth2.jwt.JwsHeader;

import java.time.Duration;
import java.time.Instant;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Signing and checking of login tokens, and the refusal to start without a proper secret. No database. */
class JwtConfigTest {

    private static final String SECRET = "fake-secret-for-unit-tests-only-0123456789";

    private final JwtConfig config = new JwtConfig();
    private final JwtEncoder encoder = config.jwtEncoder(SECRET);
    private final JwtDecoder decoder = config.jwtDecoder(SECRET);
    private final AccessTokenService tokens = new AccessTokenService(encoder);

    private static String encode(JwtEncoder with, String issuer, String subject, Instant expiresAt) {
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(issuer).subject(subject)
                .issuedAt(expiresAt.minusSeconds(3600)).expiresAt(expiresAt).build();
        return with.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(), claims))
                .getTokenValue();
    }

    @Test
    void anIssuedTokenIsAcceptedAndCarriesOnlyTheUserIdAndTimes() {
        Jwt jwt = decoder.decode(tokens.issue(42L));

        assertThat(jwt.getSubject()).isEqualTo("42");
        assertThat(jwt.getHeaders()).containsEntry("alg", "HS256");
        assertThat(jwt.getClaims()).containsOnlyKeys("iss", "sub", "iat", "exp");
        assertThat(Duration.between(jwt.getIssuedAt(), jwt.getExpiresAt())).isEqualTo(Duration.ofMinutes(60));
    }

    @Test
    void anExpiredTokenIsRejected() {
        // two minutes: beyond the decoder's default tolerance of 60 seconds for clocks that differ
        String expired = encode(encoder, "mealmind", "42", Instant.now().minusSeconds(120));

        assertThatThrownBy(() -> decoder.decode(expired)).isInstanceOf(JwtException.class)
                .hasMessageContaining("expired");
    }

    @Test
    void aTokenSignedWithAnotherSecretOrIssuerIsRejected() {
        Instant later = Instant.now().plusSeconds(600);
        JwtEncoder stranger = config.jwtEncoder("another-fake-secret-for-unit-tests-0123456789");

        assertThatThrownBy(() -> decoder.decode(encode(stranger, "mealmind", "42", later)))
                .isInstanceOf(JwtException.class);
        assertThatThrownBy(() -> decoder.decode(encode(encoder, "somebody-else", "42", later)))
                .isInstanceOf(JwtException.class);
    }

    @Test
    void aTokenWithAChangedUserIdIsRejected() {
        String[] parts = tokens.issue(42L).split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[1])).replace("\"42\"", "\"1\"");
        String forged = parts[0] + "." + Base64.getUrlEncoder().withoutPadding().encodeToString(payload.getBytes())
                + "." + parts[2];

        assertThatThrownBy(() -> decoder.decode(forged)).isInstanceOf(JwtException.class);
    }

    @Test
    void anUnsignedTokenIsRejected() {
        Base64.Encoder base64 = Base64.getUrlEncoder().withoutPadding();
        long later = Instant.now().plusSeconds(600).getEpochSecond();
        String unsigned = base64.encodeToString("{\"alg\":\"none\"}".getBytes()) + "." + base64.encodeToString(
                ("{\"iss\":\"mealmind\",\"sub\":\"1\",\"exp\":" + later + "}").getBytes()) + ".";

        assertThatThrownBy(() -> decoder.decode(unsigned)).isInstanceOf(JwtException.class);
    }

    @Test
    void aSubjectThatIsNotAUserIdIsRejected() {
        Instant later = Instant.now().plusSeconds(600);
        for (String subject : new String[]{"admin", "0", "-1", "1 OR 1=1", "99999999999999999999"}) {
            String token = encode(encoder, "mealmind", subject, later);
            assertThatThrownBy(() -> decoder.decode(token)).as(subject).isInstanceOf(JwtException.class);
        }
        JwtClaimsSet noSubject = JwtClaimsSet.builder().issuer("mealmind").expiresAt(later).build();
        String token = encoder.encode(JwtEncoderParameters.from(
                JwsHeader.with(MacAlgorithm.HS256).build(), noSubject)).getTokenValue();
        assertThatThrownBy(() -> decoder.decode(token)).isInstanceOf(JwtException.class);
    }

    @Test
    void theApplicationDoesNotStartWithoutAStrongSecretAndTheErrorDoesNotShowIt() {
        for (String weak : new String[]{"", "   ", "too-short-secret"}) {
            new ApplicationContextRunner().withUserConfiguration(JwtConfig.class)
                    .withPropertyValues("mealmind.auth.jwt-secret=" + weak)
                    .run(context -> {
                        assertThat(context).hasFailed();
                        assertThat(context.getStartupFailure()).rootCause()
                                .hasMessageContaining("MEALMIND_JWT_SECRET")
                                .hasMessageNotContaining("too-short-secret");
                    });
        }
        new ApplicationContextRunner().withUserConfiguration(JwtConfig.class)
                .run(context -> assertThat(context).hasFailed());
    }
}
