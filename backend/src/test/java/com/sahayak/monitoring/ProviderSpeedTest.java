package com.sahayak.monitoring;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The signals the smart router ranks engines on. Getting these wrong doesn't
 * break anything visibly — it just quietly sends every message to a
 * rate-limited engine and makes the whole app feel slow.
 */
class ProviderSpeedTest {

    private final ProviderHealthService health = new ProviderHealthService();

    @Test
    void anEngineNobodyHasCalledIsAssumedUsable() {
        assertTrue(health.usable("groq"), "never tried is not the same as broken");
        assertEquals(2500, health.avgMillis("groq", 2500), "unmeasured falls back to the caller's default");
    }

    @Test
    void aRateLimitedEngineIsNotUsable() {
        health.failure("groq", "Groq", new RuntimeException("429 rate limit reached"));
        assertFalse(health.usable("groq"), "a just-rate-limited engine must drop out of first place");
    }

    @Test
    void oneSuccessClearsTheFailureStreak() {
        health.failure("groq", "Groq", new RuntimeException("429 rate limit reached"));
        assertFalse(health.usable("groq"));

        health.recordSuccess("groq", 800);
        assertTrue(health.usable("groq"), "it answered — put it back in the running");
    }

    @Test
    void speedIsSmoothedRatherThanTakenFromTheLastCall() {
        health.recordSuccess("groq", 1000);
        assertEquals(1000, health.avgMillis("groq", 9999), "first measurement sets the baseline");

        // one slow reply should nudge the average, not redefine it
        health.recordSuccess("groq", 5000);
        long after = health.avgMillis("groq", 9999);
        assertTrue(after > 1000 && after < 3000,
                "a single slow call must not relegate an engine, got " + after);
    }

    @Test
    void unmeasuredCallsDoNotCorruptTheAverage() {
        health.recordSuccess("groq", 1200);
        health.recordSuccess("groq"); // no timing available
        assertEquals(1200, health.avgMillis("groq", 9999), "a timing-free success leaves speed untouched");
    }

    @Test
    void everyKeyIsMeasuredSeparately() {
        health.recordSuccess("gemini", 500);
        health.recordSuccess("gemini:u7", 4000);
        assertEquals(500, health.avgMillis("gemini", 0));
        assertEquals(4000, health.avgMillis("gemini:u7", 0),
                "a user's own key is a different key with its own speed");
    }
}
