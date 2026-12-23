package com.mealmind.service.recommend;

import com.mealmind.service.ratelimit.TokenBuckets;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.function.LongSupplier;

/** How often one user may ask for a recommendation: a few at once, then a steady rate (see TokenBuckets). */
@Component
public final class RecommendRateLimiter {

    static final int CLEANUP_ABOVE = TokenBuckets.CLEANUP_ABOVE;

    private final TokenBuckets<Long> buckets;

    @Autowired
    public RecommendRateLimiter(@Value("${mealmind.recommend.rate-per-minute}") int perMinute,
                                @Value("${mealmind.recommend.rate-burst}") int burst) {
        this(perMinute, burst, System::nanoTime);
    }

    RecommendRateLimiter(int perMinute, int burst, LongSupplier clock) {
        if (perMinute < 1 || burst < 1) {
            throw new IllegalStateException(
                    "MEALMIND_RECOMMEND_RATE_PER_MINUTE and MEALMIND_RECOMMEND_RATE_BURST must be at least 1");
        }
        this.buckets = new TokenBuckets<>(burst, Duration.ofMinutes(1).dividedBy(perMinute), clock);
    }

    /** Counts this request, or refuses it with a RateLimitedException. */
    public void check(long userId) {
        buckets.check(userId);
    }

    int trackedUsers() {
        return buckets.trackedCallers();
    }
}
