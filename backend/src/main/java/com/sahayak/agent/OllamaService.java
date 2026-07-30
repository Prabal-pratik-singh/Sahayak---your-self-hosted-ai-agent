package com.sahayak.agent;

import com.fasterxml.jackson.databind.JsonNode;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Sahayak's OWN brain: a small open model served by Ollama on the same
 * machine — zero API cost, no quota, works offline. It is strictly OPTIONAL:
 * when the Ollama container isn't running (e.g. a small cloud VM), the
 * router quietly falls back to the Groq quick lane, then the full engines.
 *
 * The model is pulled automatically the first time Ollama is seen without
 * it, so `docker compose up` is genuinely the whole setup.
 */
@Service
public class OllamaService {

    private static final Logger log = LoggerFactory.getLogger(OllamaService.class);
    private static final long PROBE_CACHE_MS = 30_000;

    private final RestClient probeHttp; // short timeouts: must never stall a chat turn
    private final RestClient pullHttp;  // very long read timeout: model downloads take minutes
    private final ChatClientFactory factory;
    private final String baseUrl;
    private final String model;

    private volatile boolean cachedAvailable;
    private volatile long lastProbeAt;
    private volatile ChatClient client;
    private final AtomicBoolean pullStarted = new AtomicBoolean(false);

    public OllamaService(ChatClientFactory factory,
                         @Value("${app.ollama.base-url:http://localhost:11434}") String baseUrl,
                         @Value("${app.ollama.model:llama3.2:3b}") String model) {
        this.factory = factory;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.model = model;
        this.probeHttp = RestClient.builder()
                .requestFactory(timeoutFactory(Duration.ofSeconds(2), Duration.ofSeconds(3)))
                .build();
        this.pullHttp = RestClient.builder()
                .requestFactory(timeoutFactory(Duration.ofSeconds(5), Duration.ofMinutes(45)))
                .build();
    }

    public String model() {
        return model;
    }

    /** Ready to answer? Cached for 30s so chat turns never wait on a dead socket. */
    public boolean available() {
        long now = System.currentTimeMillis();
        if (now - lastProbeAt > PROBE_CACHE_MS) {
            lastProbeAt = now;
            cachedAvailable = probe();
        }
        return cachedAvailable;
    }

    /** The chat client for the local model (memory-sharing, OpenAI protocol). */
    public ChatClient client() {
        if (client == null) {
            client = factory.createOpenAiCompatible(baseUrl, model);
        }
        return client;
    }

    private boolean probe() {
        try {
            JsonNode tags = probeHttp.get()
                    .uri(URI.create(baseUrl + "/api/tags"))
                    .retrieve()
                    .body(JsonNode.class);
            boolean present = false;
            if (tags != null) {
                for (JsonNode m : tags.path("models")) {
                    String name = m.path("name").asText("");
                    if (name.equals(model) || name.startsWith(model + ":") || model.startsWith(name)) {
                        present = true;
                        break;
                    }
                }
            }
            if (!present) {
                startPullOnce(); // server is up but the brain isn't downloaded yet
            }
            return present;
        } catch (Exception e) {
            return false; // Ollama not running — the lane simply folds away
        }
    }

    /** Downloads the model in the background, exactly once per process. */
    private void startPullOnce() {
        if (!pullStarted.compareAndSet(false, true)) {
            return;
        }
        Thread puller = new Thread(() -> {
            log.info("Local brain: pulling model '{}' from Ollama's library (one-time, ~2 GB — "
                    + "the local lane activates automatically when done)", model);
            try {
                pullHttp.post()
                        .uri(URI.create(baseUrl + "/api/pull"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .body(Map.of("model", model, "stream", false))
                        .retrieve()
                        .toBodilessEntity();
                log.info("Local brain: model '{}' is ready — chit-chat now costs nothing", model);
            } catch (Exception e) {
                log.warn("Local brain: could not pull model '{}' ({}). Will not retry until restart; "
                        + "the router keeps using the API lanes.", model, e.getMessage());
            }
        }, "ollama-model-pull");
        puller.setDaemon(true);
        puller.start();
    }

    private static JdkClientHttpRequestFactory timeoutFactory(Duration connect, Duration read) {
        JdkClientHttpRequestFactory f = new JdkClientHttpRequestFactory(
                HttpClient.newBuilder().connectTimeout(connect).build());
        f.setReadTimeout(read);
        return f;
    }
}
