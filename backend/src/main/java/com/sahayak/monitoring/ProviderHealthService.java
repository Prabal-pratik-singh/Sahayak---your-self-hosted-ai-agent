package com.sahayak.monitoring;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.LongAdder;

/**
 * Live usage & failure tracking for every AI provider. Each call is recorded;
 * failures are classified so both the chat error and the health panel can say
 * WHICH provider failed and WHY, in plain language. In-memory on purpose —
 * Sahayak runs as a single instance and history resets with the process.
 */
@Service
public class ProviderHealthService {

    private static final Logger log = LoggerFactory.getLogger(ProviderHealthService.class);

    public record ErrorInfo(String category, String message, String at) {
    }

    public record HealthSnapshot(long totalRequests, long totalFailures, int consecutiveFailures,
                                 ErrorInfo lastError, String lastSuccessAt) {
    }

    /**
     * ok = last call worked; limited = quota; error = bad key; down = unreachable.
     * Shared by the per-user health popover and the owner's dashboard so they can
     * never disagree about whether an engine is healthy.
     */
    public static String statusOf(HealthSnapshot s) {
        if (s == null || s.consecutiveFailures() == 0) {
            return "ok";
        }
        // an old failure with nothing after it fades back to ok after 10 minutes
        if (s.lastError() != null && java.time.LocalDateTime.parse(s.lastError().at())
                .isBefore(java.time.LocalDateTime.now().minus(java.time.Duration.ofMinutes(10)))) {
            return "ok";
        }
        return switch (s.lastError() != null ? s.lastError().category() : "") {
            case "QUOTA" -> "limited";
            case "INVALID_KEY" -> "error";
            default -> "down";
        };
    }

    private static final class Stats {
        final LongAdder total = new LongAdder();
        final LongAdder failures = new LongAdder();
        final AtomicInteger consecutive = new AtomicInteger();
        volatile ErrorInfo lastError;
        volatile String lastSuccessAt;
    }

    private final ConcurrentHashMap<String, Stats> byProvider = new ConcurrentHashMap<>();

    public void recordSuccess(String providerId) {
        Stats stats = statsFor(providerId);
        stats.total.increment();
        stats.consecutive.set(0);
        stats.lastSuccessAt = LocalDateTime.now().toString();
    }

    /**
     * Records and classifies a failure; returns the exception to rethrow so
     * callers do {@code throw health.failure(...)}. Already-classified
     * exceptions pass through untouched (no double counting).
     */
    public ProviderException failure(String providerId, String providerLabel, Throwable error) {
        if (error instanceof ProviderException alreadyRecorded) {
            return alreadyRecorded;
        }
        Stats stats = statsFor(providerId);
        stats.total.increment();
        stats.failures.increment();
        int streak = stats.consecutive.incrementAndGet();

        AiErrorCategory category = AiErrorClassifier.classify(error);
        String reason = AiErrorClassifier.providerReason(error);

        // Two audiences, two messages. The user gets one clean sentence; the
        // owner's health panel keeps the provider's raw words, which is the
        // thing that actually identifies a broken key or a renamed model.
        String userMessage = AiErrorClassifier.friendly(category, providerLabel);
        String diagnostic = (reason != null && category != AiErrorCategory.TIMEOUT)
                ? userMessage + " (Provider said: \"" + reason + "\")"
                : userMessage;
        stats.lastError = new ErrorInfo(category.name(), diagnostic, LocalDateTime.now().toString());

        log.warn("AI provider '{}' failure #{} [{}]: {}", providerId, streak, category,
                reason != null ? reason : String.valueOf(error));
        // providerId may be a per-user health scope like "gemini:u4" — the
        // exception (and API error body) should carry only the clean id.
        String cleanId = providerId.contains(":") ? providerId.substring(0, providerId.indexOf(':')) : providerId;
        return new ProviderException(cleanId, providerLabel, category, userMessage, error);
    }

    public Map<String, HealthSnapshot> snapshot() {
        Map<String, HealthSnapshot> out = new ConcurrentHashMap<>();
        byProvider.forEach((id, s) -> out.put(id, new HealthSnapshot(
                s.total.sum(), s.failures.sum(), s.consecutive.get(), s.lastError, s.lastSuccessAt)));
        return out;
    }

    private Stats statsFor(String providerId) {
        return byProvider.computeIfAbsent(providerId, id -> new Stats());
    }
}
