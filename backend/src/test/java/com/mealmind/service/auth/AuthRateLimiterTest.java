package com.mealmind.service.auth;

import com.mealmind.exception.RateLimitedException;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The limits per address, with a clock that only moves when the test says so. */
class AuthRateLimiterTest {

    private static final String HOME = "203.0.113.7";
    private static final String OFFICE = "198.51.100.9";

    private long now;

    /** Logins: 3 at once, then one per minute. Accounts: 2 at once, then one every 12 minutes. */
    private final AuthRateLimiter limiter = new AuthRateLimiter(60, 3, 5, 2, () -> now);

    private static void assertRefused(Runnable attempt, long retryAfterSeconds) {
        assertThatThrownBy(attempt::run).isInstanceOfSatisfying(RateLimitedException.class,
                e -> assertThat(e.retryAfterSeconds()).isEqualTo(retryAfterSeconds));
    }

    @Test
    void afterTheBurstOneLoginPerMinuteIsLeft() {
        for (int i = 0; i < 3; i++) {
            assertThatCode(() -> limiter.checkLogin(HOME)).doesNotThrowAnyException();
        }
        assertRefused(() -> limiter.checkLogin(HOME), 60);
        now += Duration.ofMinutes(1).toNanos();
        assertThatCode(() -> limiter.checkLogin(HOME)).doesNotThrowAnyException();
        assertRefused(() -> limiter.checkLogin(HOME), 60);
    }

    @Test
    void loginsAndNewAccountsAreCountedSeparatelyAndPerAddress() {
        limiter.checkRegistration(HOME);
        limiter.checkRegistration(HOME);
        assertRefused(() -> limiter.checkRegistration(HOME), 12 * 60);

        assertThatCode(() -> limiter.checkLogin(HOME)).doesNotThrowAnyException();
        assertThatCode(() -> limiter.checkRegistration(OFFICE)).doesNotThrowAnyException();
    }

    @Test
    void aLimitThatWouldBlockEverybodyIsAConfigurationError() {
        int[][] broken = {{0, 1, 1, 1}, {1, 0, 1, 1}, {1, 1, 0, 1}, {1, 1, 1, 0}};
        for (int[] limits : broken) {
            assertThatThrownBy(() -> new AuthRateLimiter(limits[0], limits[1], limits[2], limits[3]))
                    .isInstanceOf(IllegalStateException.class).hasMessageContaining("MEALMIND_LOGIN_");
        }
    }
}
