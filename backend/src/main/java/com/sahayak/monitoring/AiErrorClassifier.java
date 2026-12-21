package com.sahayak.monitoring;

import org.springframework.web.client.ResourceAccessException;

import java.net.ConnectException;
import java.net.SocketTimeoutException;
import java.net.UnknownHostException;
import java.util.concurrent.TimeoutException;

/**
 * Turns whatever exception an AI SDK throws into a category and a
 * plain-language sentence. Works on the exception CHAIN and on message
 * text, so it is provider-agnostic: Gemini, OpenAI and Anthropic all wrap
 * their HTTP errors differently, but the words and codes are recognizable.
 */
public final class AiErrorClassifier {

    private AiErrorClassifier() {
    }

    public static AiErrorCategory classify(Throwable error) {
        // Timeouts first, across the WHOLE chain: the HTTP client wraps a read
        // timeout in ResourceAccessException, which would otherwise read as a
        // network fault one level up.
        for (Throwable t = error; t != null; t = next(t)) {
            if (t instanceof TimeoutException || t instanceof SocketTimeoutException) {
                return AiErrorCategory.TIMEOUT;
            }
        }
        for (Throwable t = error; t != null; t = next(t)) {
            if (t instanceof UnknownHostException || t instanceof ConnectException
                    || t instanceof ResourceAccessException) {
                return AiErrorCategory.NETWORK;
            }
            // The provider library choked on what the engine sent back — Spring
            // AI's Gemini client calls modelVersion().get() on every chunk and
            // throws "No value present" when one lacks it. The engine is
            // misbehaving, so treat it like an outage: fail over, don't dead-end.
            if (t instanceof java.util.NoSuchElementException) {
                return AiErrorCategory.PROVIDER_DOWN;
            }
            String m = t.getMessage() == null ? "" : t.getMessage().toLowerCase();
            // The MODEL botched a tool call's syntax (llama does this under
            // many tools) — the request itself was fine, a retry usually works.
            if (m.contains("tool_use_failed") || m.contains("failed to call a function")
                    || m.contains("tool call validation failed")) {
                return AiErrorCategory.TOOL_CALL_FLAKE;
            }
            if (m.contains("429") || m.contains("quota") || m.contains("rate limit")
                    || m.contains("rate_limit") || m.contains("resource_exhausted")
                    || m.contains("too many requests")
                    // out of money reads as out of capacity to the user, and it
                    // must fail over like one — DeepSeek says "Insufficient
                    // Balance", OpenAI "insufficient_quota", others "billing".
                    || m.contains("insufficient balance") || m.contains("insufficient_quota")
                    || m.contains("insufficient funds") || m.contains("billing")
                    || m.contains("payment required") || m.contains("402")) {
                return AiErrorCategory.QUOTA;
            }
            if (m.contains("401") || m.contains("403") || m.contains("api key not valid")
                    || m.contains("invalid api key") || m.contains("invalid x-api-key")
                    || m.contains("incorrect api key") || m.contains("unauthorized")
                    || m.contains("unauthenticated") || m.contains("permission denied")
                    || m.contains("authentication")) {
                return AiErrorCategory.INVALID_KEY;
            }
            // A wrong/retired model name — providers (esp. Groq) rename models
            // often. Check before the generic 5xx bucket.
            if (m.contains("404") || m.contains("model_not_found") || m.contains("model not found")
                    || m.contains("decommission") || m.contains("does not exist")
                    || m.contains("no such model") || m.contains("model_decommissioned")) {
                return AiErrorCategory.MODEL_UNAVAILABLE;
            }
            if (m.contains("503") || m.contains("502") || m.contains("500")
                    || m.contains("overloaded") || m.contains("unavailable")
                    || m.contains("internal server error") || m.contains("bad gateway")) {
                return AiErrorCategory.PROVIDER_DOWN;
            }
            if (m.contains("timed out") || m.contains("timeout")) {
                return AiErrorCategory.TIMEOUT;
            }
        }
        return AiErrorCategory.UNKNOWN;
    }

    /**
     * One clear sentence for the person in the chat.
     *
     * Which engine was being used is Sahayak's business, not theirs — a user
     * who never chose "Groq" cannot act on "Groq is rate-limited", and by the
     * time they see this the router has already tried the alternatives. So the
     * everyday failures speak as Sahayak and offer the one thing that actually
     * fixes a shared-quota problem: their own key. Faults only the OWNER can
     * repair still name the provider, because that name is the fix.
     */
    public static String friendly(AiErrorCategory category, String providerLabel) {
        return switch (category) {
            case QUOTA -> "Sahayak's free AI capacity is used up for the moment — it refills shortly, "
                    + "so please try again in a few minutes. To keep going right now with no limit, add "
                    + "your own free AI key in Settings → AI engine keys. It takes about two minutes and "
                    + "costs nothing.";
            case INVALID_KEY -> providerLabel + " rejected the API key — it looks invalid, expired, or "
                    + "missing permissions. If it's your own key, re-add it in Settings → AI engine keys.";
            case MODEL_UNAVAILABLE -> providerLabel + " no longer offers the configured model (providers "
                    + "rename or retire them). The server owner should update the model name for " + providerLabel + ".";
            case TOOL_CALL_FLAKE -> "Sahayak stumbled while using one of its tools — an occasional quirk "
                    + "of free AI models. It retried automatically; if you see this again, send the "
                    + "message once more.";
            case PROVIDER_DOWN -> "Sahayak is having trouble reaching its AI right now. "
                    + "Please try again in a moment.";
            case NETWORK -> "Sahayak couldn't reach the internet just now. Please try again shortly.";
            case TIMEOUT -> "That one took too long to answer. Please try again.";
            case UNKNOWN -> "Something went wrong answering that. Please try again.";
        };
    }

    /** The deepest useful raw message from the provider, tidied for display. */
    public static String providerReason(Throwable error) {
        String reason = null;
        for (Throwable t = error; t != null; t = next(t)) {
            if (t.getMessage() != null && !t.getMessage().isBlank()) {
                reason = t.getMessage();
            }
        }
        if (reason == null) {
            return null;
        }
        reason = reason.replaceAll("\\s+", " ").strip();
        return reason.length() <= 180 ? reason : reason.substring(0, 180) + "…";
    }

    private static Throwable next(Throwable t) {
        return t.getCause() == t ? null : t.getCause();
    }
}
