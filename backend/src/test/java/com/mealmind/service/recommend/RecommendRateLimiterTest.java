package com.mealmind.service.recommend;

import com.mealmind.exception.RateLimitedException;
import org.junit.jupiter.api.Test;

import java.time.Duration;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.IntStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** The limit of one user, with a clock that only moves when the test says so. */
class RecommendRateLimiterTest {

    private static final long ANN = 1L;
    private static final long BOB = 2L;

    private long now = -5_000_000_000L; // System.nanoTime() may be negative

    /** 10 per minute, that is one every 6 seconds; 5 at once. */
    private final RecommendRateLimiter limiter = new RecommendRateLimiter(10, 5, () -> now);

    private void wait(Duration duration) {
        now += duration.toNanos();
    }

    private void assertAllowed(long user, int times) {
        for (int i = 0; i < times; i++) {
            assertThatCode(() -> limiter.check(user)).doesNotThrowAnyException();
        }
    }

    private void assertRefused(long user, long retryAfterSeconds) {
        assertThatThrownBy(() -> limiter.check(user)).isInstanceOfSatisfying(RateLimitedException.class,
                e -> assertThat(e.retryAfterSeconds()).isEqualTo(retryAfterSeconds));
    }

    @Test
    void aBurstIsAllowedAndThenOneRequestPerInterval() {
        assertAllowed(ANN, 5);
        assertRefused(ANN, 6);
        wait(Duration.ofMillis(5500));
        assertRefused(ANN, 1);          // half a second left, rounded up; asking too early costs nothing
        wait(Duration.ofMillis(500));
        assertAllowed(ANN, 1);
        assertRefused(ANN, 6);
    }

    @Test
    void aLongPauseNeverSavesUpMoreThanTheBurst() {
        assertAllowed(ANN, 5);
        wait(Duration.ofHours(1));
        assertAllowed(ANN, 5);
        assertRefused(ANN, 6);
    }

    @Test
    void oneUserDoesNotUseUpTheLimitOfAnother() {
        assertAllowed(ANN, 5);
        assertRefused(ANN, 6);
        assertAllowed(BOB, 5);
    }

    @Test
    void parallelRequestsCannotSlipThroughTogether() {
        AtomicInteger allowed = new AtomicInteger();
        IntStream.range(0, 200).parallel().forEach(i -> {
            try {
                limiter.check(ANN);
                allowed.incrementAndGet();
            } catch (RateLimitedException expected) {
                // counted by its absence
            }
        });
        assertThat(allowed).hasValue(5);
    }

    @Test
    void usersWithAFullBucketAreForgottenWhenThereAreManyButLimitedOnesAreKept() {
        for (long user = 1; user <= RecommendRateLimiter.CLEANUP_ABOVE; user++) {
            limiter.check(user);
        }
        assertThat(limiter.trackedUsers()).isEqualTo(RecommendRateLimiter.CLEANUP_ABOVE);
        wait(Duration.ofSeconds(6));
        long busy = -1;
        assertAllowed(busy, 5);

        assertThat(limiter.trackedUsers()).isEqualTo(1);
        assertRefused(busy, 6);
    }

    @Test
    void aLimitThatWouldBlockEverybodyIsAConfigurationError() {
        assertThatThrownBy(() -> new RecommendRateLimiter(0, 5)).isInstanceOf(IllegalStateException.class);
        assertThatThrownBy(() -> new RecommendRateLimiter(10, 0)).isInstanceOf(IllegalStateException.class);
    }
}
