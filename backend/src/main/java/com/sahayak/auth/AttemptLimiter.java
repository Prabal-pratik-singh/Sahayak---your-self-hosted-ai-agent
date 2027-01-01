package com.sahayak.auth;

import java.time.Duration;
import java.util.concurrent.ConcurrentHashMap;

/**
 * "At most N tries per key in a time window", in memory. Like RateLimiter, this
 * assumes a single backend instance.
 *
 * A try is taken BEFORE the work it guards, in one step nobody can interrupt.
 * Counting afterwards would let a hundred guesses sent at the same moment all
 * see "0 so far" and all get through.
 */
final class AttemptLimiter {

    private record Window(long startedAt, int count) {
    }

    private final ConcurrentHashMap<String, Window> windows = new ConcurrentHashMap<>();
    private final long windowMillis;

    AttemptLimiter(Duration window) {
        this.windowMillis = window.toMillis();
    }

    /** Uses up one try. False when this key has none left in the current window. */
    boolean take(String key, int max) {
        Window window = windows.compute(key, (k, old) -> old == null || expired(old)
                ? new Window(System.currentTimeMillis(), 1)
                : new Window(old.startedAt(), old.count() + 1));
        return window.count() <= max;
    }

    /** Returns one try, for an attempt that turned out to be fine. */
    void giveBack(String key) {
        windows.computeIfPresent(key, (k, old) -> old.count() <= 1
                ? null
                : new Window(old.startedAt(), old.count() - 1));
    }

    void clear(String key) {
        windows.remove(key);
    }

    /** Forgets every key that starts with this, e.g. one email from all addresses. */
    void clearAll(String prefix) {
        windows.keySet().removeIf(key -> key.startsWith(prefix));
    }

    /** Drops finished windows, so made-up emails can't grow the map forever. */
    void prune() {
        windows.values().removeIf(this::expired);
    }

    private boolean expired(Window window) {
        return System.currentTimeMillis() - window.startedAt() >= windowMillis;
    }
}
