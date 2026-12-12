package com.cuffcl.discordlink.link;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;
import java.util.function.LongSupplier;

/**
 * Sliding-window limit on failed attempts per key (a Discord user id). Without it one Discord account could keep
 * guessing until it hits another player's pending code and links that Minecraft account to itself.
 */
final class AttemptLimiter {

    private final int maxFailures;
    private final long windowMs;
    private final LongSupplier clock;
    private final Map<String, Deque<Long>> failures = new HashMap<>();

    AttemptLimiter(int maxFailures, long windowMs, LongSupplier clock) {
        this.maxFailures = Math.max(1, maxFailures);
        this.windowMs = Math.max(1_000L, windowMs);
        this.clock = clock;
    }

    /** Milliseconds until the key may try again, or 0 if it is not blocked. */
    synchronized long blockedForMs(String key) {
        Deque<Long> times = failures.get(key);
        if (times == null) {
            return 0;
        }
        long now = clock.getAsLong();
        prune(times, now);
        if (times.isEmpty()) {
            failures.remove(key);
            return 0;
        }
        return times.size() < maxFailures ? 0 : Math.max(1, times.peekFirst() + windowMs - now);
    }

    synchronized void recordFailure(String key) {
        long now = clock.getAsLong();
        Deque<Long> times = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        prune(times, now);
        times.addLast(now);
    }

    synchronized void reset(String key) {
        failures.remove(key);
    }

    /** Forgets keys whose failures have all left the window. */
    synchronized void purge() {
        long now = clock.getAsLong();
        for (Iterator<Deque<Long>> it = failures.values().iterator(); it.hasNext(); ) {
            Deque<Long> times = it.next();
            prune(times, now);
            if (times.isEmpty()) {
                it.remove();
            }
        }
    }

    synchronized int trackedKeys() {
        return failures.size();
    }

    private void prune(Deque<Long> times, long now) {
        while (!times.isEmpty() && now - times.peekFirst() >= windowMs) {
            times.removeFirst();
        }
    }
}
