// `RateLimiter.java`: Limits how often a player can send each kind of request
package com.vividpaintings.server;

import java.util.EnumMap;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Every request needs a token. Tokens come back slowly, but some can be saved up for short bursts.
 * <br>The limits are higher than anything a normal player can reach
 */
final class RateLimiter {
    private static final double SECOND = 1.0E9;

    enum Kind {
        UPLOAD(20, 1),
        CHECK_FILE(512, 100), // Entering an area with many paintings needs a lot of these at once
        SHOW_GALLERY(8, 4),
        EDIT_GALLERY(10, 2),
        FAVORITE(20, 5),
        EDIT_PAINTING(30, 12), // Sent repeatedly while moving a slider
        ATTACK(10, 10),
        WAND(40, 20), // Sent for each step of the mouse wheel
        REPORT(5, 0.1),
        REVIEW(10, 4),
        CONFIG(10, 2);

        private final double burst;
        private final double perSecond;

        Kind(double burst, double perSecond) {
            this.burst = burst;
            this.perSecond = perSecond;
        }
    }

    private final LongSupplier clock;
    private final Map<Kind, Bucket> buckets = new EnumMap<>(Kind.class);

    /**
     * The tokens for one kind of request
     */
    private static final class Bucket {
        private double tokens;
        private long updated;
    }

    RateLimiter(LongSupplier clock) {
        this.clock = clock;
    }

    /**
     * Take a token
     * @return true if the request is allowed, false if there were too many
     */
    boolean allows(Kind kind) {
        long now = clock.getAsLong();
        Bucket bucket = buckets.get(kind);
        if (bucket == null) {
            bucket = new Bucket();
            bucket.tokens = kind.burst;
            buckets.put(kind, bucket);
        } else {
            bucket.tokens = Math.min(kind.burst, bucket.tokens + (now - bucket.updated) / SECOND * kind.perSecond);
        }
        bucket.updated = now;

        if (bucket.tokens < 1) return false;
        bucket.tokens--;
        return true;
    }
}
