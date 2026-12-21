package com.mealmind.service.recommend;

import com.mealmind.exception.RateLimitedException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * How often one user may ask for a recommendation: a few at once, then a steady rate (a token bucket per user). Instead
 * of counting tokens it saves up time: each request costs the interval between two requests. Whole nanoseconds, because
 * fractions of a token would add up to rounding errors.
 *
 * In memory, so it counts per process and starts full after a restart. With several backend instances every one of them
 * would allow the full rate; the counters would have to move to a shared store such as Redis (see docs/security.md).
 */
@Component
public final class RecommendRateLimiter {

    /** Above this many users the ones that are back at a full bucket are forgotten; a new bucket starts full anyway. */
    static final int CLEANUP_ABOVE = 10_000;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /** Saved time at a moment, and how long the request that led here has to wait (0: it was allowed). */
    private record Bucket(long saved, long at, long waitNanos) {
    }

    private final ConcurrentHashMap<Long, Bucket> buckets = new ConcurrentHashMap<>();
    private final long cost;
    private final long full;
    private final LongSupplier clock;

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
        this.cost = 60 * NANOS_PER_SECOND / perMinute;
        this.full = Math.multiplyExact(burst, cost);
        this.clock = clock;
    }

    /** Counts this request, or refuses it with a RateLimitedException. */
    public void check(long userId) {
        long now = clock.getAsLong();
        // compute() is atomic per user, so parallel requests of one user cannot both take the last free place.
        Bucket bucket = buckets.compute(userId, (id, old) -> take(old, now));
        if (buckets.size() > CLEANUP_ABOVE) {
            buckets.values().removeIf(other -> savedAt(other, now) == full);
        }
        if (bucket.waitNanos > 0) {
            throw new RateLimitedException(Math.ceilDiv(bucket.waitNanos, NANOS_PER_SECOND));
        }
    }

    int trackedUsers() {
        return buckets.size();
    }

    private Bucket take(Bucket old, long now) {
        long saved = old == null ? full : savedAt(old, now);
        return saved >= cost ? new Bucket(saved - cost, now, 0) : new Bucket(saved, now, cost - saved);
    }

    private long savedAt(Bucket bucket, long now) {
        return Math.min(full, bucket.saved + Math.max(0, now - bucket.at));
    }
}
