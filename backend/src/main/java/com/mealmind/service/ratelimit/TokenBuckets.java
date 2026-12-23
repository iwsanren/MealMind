package com.mealmind.service.ratelimit;

import com.mealmind.exception.RateLimitedException;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.LongSupplier;

/**
 * A token bucket per caller: a few requests at once, then a steady rate. Instead of counting tokens it saves up time:
 * each request costs the interval between two requests. Whole nanoseconds, because fractions of a token would add up to
 * rounding errors.
 *
 * In memory, so it counts per process and starts full after a restart. With several backend instances every one of them
 * would allow the full rate; the counters would have to move to a shared store such as Redis (see docs/security.md).
 */
public final class TokenBuckets<K> {

    /** Above this many callers, those back at a full bucket are forgotten; a new bucket starts full anyway. */
    public static final int CLEANUP_ABOVE = 10_000;
    private static final long NANOS_PER_SECOND = 1_000_000_000L;

    /** Saved time at a moment, and how long the request that led here has to wait (0: it was allowed). */
    private record Bucket(long saved, long at, long waitNanos) {
    }

    private final ConcurrentHashMap<K, Bucket> buckets = new ConcurrentHashMap<>();
    private final long cost;
    private final long full;
    private final LongSupplier clock;

    /** clock: nanoseconds that only move forward, such as System::nanoTime. */
    public TokenBuckets(int burst, Duration interval, LongSupplier clock) {
        this.cost = interval.toNanos();
        this.full = Math.multiplyExact(burst, cost);
        this.clock = clock;
    }

    /** Counts this request, or refuses it with a RateLimitedException. */
    public void check(K caller) {
        long now = clock.getAsLong();
        // compute() is atomic per caller, so parallel requests of one caller cannot both take the last free place.
        Bucket bucket = buckets.compute(caller, (id, old) -> take(old, now));
        if (buckets.size() > CLEANUP_ABOVE) {
            buckets.values().removeIf(other -> savedAt(other, now) == full);
        }
        if (bucket.waitNanos > 0) {
            throw new RateLimitedException(Math.ceilDiv(bucket.waitNanos, NANOS_PER_SECOND));
        }
    }

    public int trackedCallers() {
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
