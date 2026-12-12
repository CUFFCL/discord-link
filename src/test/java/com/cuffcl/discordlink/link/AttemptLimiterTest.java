package com.cuffcl.discordlink.link;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.concurrent.atomic.AtomicLong;
import org.junit.jupiter.api.Test;

class AttemptLimiterTest {

    private final AtomicLong now = new AtomicLong(1_000_000L);
    private final AttemptLimiter limiter = new AttemptLimiter(3, 60_000L, now::get);

    @Test
    void allowsAttemptsBelowTheLimit() {
        limiter.recordFailure("user");
        limiter.recordFailure("user");
        assertEquals(0, limiter.blockedForMs("user"));
    }

    @Test
    void blocksAtTheLimitUntilTheOldestFailureLeavesTheWindow() {
        limiter.recordFailure("user");
        now.addAndGet(10_000);
        limiter.recordFailure("user");
        limiter.recordFailure("user");

        assertEquals(50_000, limiter.blockedForMs("user"));

        now.addAndGet(50_000);
        assertEquals(0, limiter.blockedForMs("user"));
    }

    @Test
    void keysAreIndependent() {
        for (int i = 0; i < 3; i++) {
            limiter.recordFailure("attacker");
        }
        assertTrue(limiter.blockedForMs("attacker") > 0);
        assertEquals(0, limiter.blockedForMs("someone-else"));
    }

    @Test
    void resetClearsFailures() {
        for (int i = 0; i < 3; i++) {
            limiter.recordFailure("user");
        }
        limiter.reset("user");
        assertEquals(0, limiter.blockedForMs("user"));
    }

    @Test
    void unknownKeyIsNeverBlocked() {
        assertEquals(0, limiter.blockedForMs("nobody"));
    }

    @Test
    void purgeForgetsKeysOutsideTheWindow() {
        limiter.recordFailure("old");
        now.addAndGet(30_000);
        limiter.recordFailure("recent");
        now.addAndGet(30_000);

        limiter.purge();

        assertEquals(1, limiter.trackedKeys());
        assertEquals(0, limiter.blockedForMs("old"));
    }
}
