package com.sahayak.monitoring;

import org.junit.jupiter.api.Test;

import java.net.UnknownHostException;
import java.util.List;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class AiErrorClassifierTest {

    @Test
    void classifiesGeminiQuotaError() {
        // the real shape Gemini free tier returns
        var e = new RuntimeException("Failed to generate content",
                new RuntimeException("429 . You exceeded your current quota, please check your plan"));
        assertEquals(AiErrorCategory.QUOTA, AiErrorClassifier.classify(e));
    }

    /** A read timeout arrives wrapped in Spring's ResourceAccessException — still a timeout, not a network fault. */
    @Test
    void readTimeoutWrappedByTheHttpClientIsATimeout() {
        var e = new org.springframework.web.client.ResourceAccessException(
                "I/O error on POST request: Read timed out", new java.net.SocketTimeoutException("Read timed out"));
        assertEquals(AiErrorCategory.TIMEOUT, AiErrorClassifier.classify(e));
    }

    /**
     * Spring AI's Gemini client crashes with "No value present" on a reply chunk
     * that lacks modelVersion. That is the engine misbehaving — another engine
     * must take over instead of the person seeing an error.
     */
    @Test
    void aMalformedReplyFromTheEngineCountsAsTheEngineBeingDown() {
        var e = new RuntimeException(new java.util.NoSuchElementException("No value present"));
        assertEquals(AiErrorCategory.PROVIDER_DOWN, AiErrorClassifier.classify(e));
    }

    /** Out of money must behave like out of capacity: fail over, don't dead-end. */
    @Test
    void classifiesEmptyBalanceAsQuota() {
        assertEquals(AiErrorCategory.QUOTA,
                AiErrorClassifier.classify(new RuntimeException("402 - {\"message\":\"Insufficient Balance\"}")));
        assertEquals(AiErrorCategory.QUOTA,
                AiErrorClassifier.classify(new RuntimeException("You exceeded your current quota (insufficient_quota)")));
    }

    @Test
    void classifiesInvalidKeys() {
        assertEquals(AiErrorCategory.INVALID_KEY,
                AiErrorClassifier.classify(new RuntimeException("400 API key not valid. Please pass a valid API key.")));
        assertEquals(AiErrorCategory.INVALID_KEY,
                AiErrorClassifier.classify(new RuntimeException("401 Unauthorized - incorrect API key provided")));
        assertEquals(AiErrorCategory.INVALID_KEY,
                AiErrorClassifier.classify(new RuntimeException("PERMISSION_DENIED: permission denied for model")));
    }

    @Test
    void classifiesRetiredModelAsModelUnavailable() {
        assertEquals(AiErrorCategory.MODEL_UNAVAILABLE,
                AiErrorClassifier.classify(new RuntimeException(
                        "404 - {\"error\":{\"message\":\"The model `llama-3.1-70b` has been decommissioned\"}}")));
        assertEquals(AiErrorCategory.MODEL_UNAVAILABLE,
                AiErrorClassifier.classify(new RuntimeException("model_not_found: no such model")));
    }

    @Test
    void classifiesProviderDowntime() {
        assertEquals(AiErrorCategory.PROVIDER_DOWN,
                AiErrorClassifier.classify(new RuntimeException("503 Service Unavailable")));
        assertEquals(AiErrorCategory.PROVIDER_DOWN,
                AiErrorClassifier.classify(new RuntimeException("The model is overloaded. Please try again later.")));
    }

    @Test
    void classifiesNetworkAndTimeout() {
        assertEquals(AiErrorCategory.NETWORK,
                AiErrorClassifier.classify(new RuntimeException("boom", new UnknownHostException("api.example.com"))));
        assertEquals(AiErrorCategory.TIMEOUT, AiErrorClassifier.classify(new TimeoutException()));
        assertEquals(AiErrorCategory.UNKNOWN, AiErrorClassifier.classify(new RuntimeException("weird")));
    }

    /**
     * A user never chose "Gemini" and cannot act on Gemini being rate-limited —
     * by the time they see this, the router has already tried the alternatives.
     * So everyday failures speak as Sahayak and point at the one thing that
     * actually fixes a shared-quota problem.
     */
    @Test
    void everydayFailuresDoNotNameTheEngine() {
        String quota = AiErrorClassifier.friendly(AiErrorCategory.QUOTA, "Gemini");
        assertFalse(quota.contains("Gemini"), quota);
        assertTrue(quota.contains("Sahayak"), quota);
        assertTrue(quota.contains("your own free AI key"), "should offer the way out: " + quota);

        for (AiErrorCategory c : List.of(AiErrorCategory.PROVIDER_DOWN, AiErrorCategory.NETWORK,
                AiErrorCategory.TIMEOUT, AiErrorCategory.UNKNOWN, AiErrorCategory.TOOL_CALL_FLAKE)) {
            String msg = AiErrorClassifier.friendly(c, "Gemini");
            assertFalse(msg.contains("Gemini"), c + ": " + msg);
        }
    }

    /** Faults only the owner can repair still name the engine — the name IS the fix. */
    @Test
    void ownerFixableFaultsStillNameTheEngine() {
        assertTrue(AiErrorClassifier.friendly(AiErrorCategory.INVALID_KEY, "Mistral").contains("Mistral"));
        assertTrue(AiErrorClassifier.friendly(AiErrorCategory.MODEL_UNAVAILABLE, "Mistral").contains("Mistral"));
    }

    @Test
    void providerReasonIsTrimmedAndSingleLine() {
        var e = new RuntimeException("outer", new RuntimeException("inner\nline   two   " + "x".repeat(300)));
        String reason = AiErrorClassifier.providerReason(e);
        assertTrue(reason.length() <= 181, reason);
        assertTrue(reason.startsWith("inner line two"), reason);
    }
}
