package com.mealmind.security;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The refusal to start without proper service tokens. No database. */
class ServiceTokensTest {

    private static final String INTERNAL = "fake-internal-token-for-unit-tests-0123456789";
    private static final String AI_SERVICE = "fake-ai-service-token-for-unit-tests-0123456789";
    private static final String JWT = "fake-jwt-secret-for-unit-tests-0123456789";

    @Test
    void onlyTheExactInternalTokenIsRecognised() {
        ServiceTokens tokens = new ServiceTokens(INTERNAL + "\n", " " + AI_SERVICE, JWT, true); // trimmed

        assertThat(tokens.isInternalToken(INTERNAL)).isTrue();
        assertThat(tokens.isInternalToken("")).isFalse();
        assertThat(tokens.isInternalToken(INTERNAL + "x")).isFalse();
        assertThat(tokens.isInternalToken(AI_SERVICE)).isFalse();
        assertThat(tokens.forAiService()).isEqualTo(AI_SERVICE);
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "   ", "short-fake-token"})
    void aMissingOrShortTokenIsRefusedByNameAndNeverShown(String value) {
        assertThatThrownBy(() -> new ServiceTokens(value, AI_SERVICE, JWT, false))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("MEALMIND_INTERNAL_TOKEN is missing or too short")
                .hasMessageNotContaining("short-fake-token");
        assertThatThrownBy(() -> new ServiceTokens(INTERNAL, value, JWT, true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageStartingWith("MEALMIND_AI_SERVICE_TOKEN is missing or too short")
                .hasMessageNotContaining("short-fake-token");
    }

    @Test
    void theTokenForAiServiceIsOnlyNeededWhenTheAgentIsOn() {
        assertThat(new ServiceTokens(INTERNAL, "", JWT, false).forAiService()).isEmpty();
    }

    @Test
    void oneValueForTwoJobsIsRefused() {
        for (String[] values : new String[][] {
                {INTERNAL, INTERNAL, JWT}, {JWT, AI_SERVICE, JWT}, {INTERNAL, JWT, JWT}}) {
            assertThatThrownBy(() -> new ServiceTokens(values[0], values[1], values[2], true))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("must be different values")
                    .hasMessageNotContaining("fake");
        }
    }

    @Test
    void theApplicationDoesNotStartWithoutTheInternalToken() {
        new ApplicationContextRunner().withUserConfiguration(ServiceTokens.class)
                .withPropertyValues("mealmind.auth.jwt-secret=" + JWT)
                .run(context -> assertThat(context).hasFailed().getFailure()
                        .rootCause().hasMessageContaining("MEALMIND_INTERNAL_TOKEN"));
    }
}
