package com.sahayak.images;

import com.fasterxml.jackson.databind.JsonNode;
import com.sahayak.keys.UserAiKeyService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import java.util.Map;

/**
 * Text-to-image with two engines:
 * 1. Gemini's image model — used when a Gemini key (user's own, else the
 *    server's) actually has image quota. NOTE: Google removed image
 *    GENERATION from the Gemini free tier (limit 0) — it needs billing.
 * 2. Pollinations.ai — a keyless free image API (FLUX-based), used as the
 *    automatic fallback so image generation works for every user with zero
 *    setup. Trade-off (documented for users): the prompt is sent to that
 *    third-party service.
 */
@Service
public class ImageGenerationService {

    private static final Logger log = LoggerFactory.getLogger(ImageGenerationService.class);

    /** The generated picture, ready to store as an attachment. */
    public record GeneratedImage(byte[] bytes, String mime) {
    }

    private final RestClient http;
    private final UserAiKeyService userKeys;
    private final String serverGeminiKey;
    private final String imageModel;
    private final String pollinationsKey;

    public ImageGenerationService(RestClient.Builder restClientBuilder,
                                  UserAiKeyService userKeys,
                                  @Value("${spring.ai.google.genai.api-key:}") String serverGeminiKey,
                                  @Value("${app.gemini.image-model:gemini-2.5-flash-image}") String imageModel,
                                  @Value("${app.pollinations.api-key:}") String pollinationsKey) {
        this.http = restClientBuilder.build();
        this.userKeys = userKeys;
        this.serverGeminiKey = serverGeminiKey;
        this.imageModel = imageModel;
        this.pollinationsKey = pollinationsKey;
    }

    public GeneratedImage generate(Long userId, String prompt) {
        String key = userKeys.rawKey(userId, "gemini").orElse(serverGeminiKey);
        if (!key.isBlank()) {
            try {
                return gemini(key, prompt);
            } catch (Exception e) {
                // Typical: free-tier keys have ZERO image-generation quota.
                log.info("Gemini image generation unavailable ({}) — using the free fallback engine",
                        shorten(String.valueOf(e.getMessage())));
            }
        }
        return pollinations(prompt);
    }

    private GeneratedImage gemini(String key, String prompt) {
        JsonNode response = http.post()
                .uri("https://generativelanguage.googleapis.com/v1beta/models/"
                        + imageModel + ":generateContent?key=" + key)
                .contentType(MediaType.APPLICATION_JSON)
                .body(Map.of(
                        "contents", List.of(Map.of("parts", List.of(Map.of("text", prompt)))),
                        "generationConfig", Map.of("responseModalities", List.of("TEXT", "IMAGE"))))
                .retrieve()
                .body(JsonNode.class);

        // The reply mixes parts: text commentary and/or the image as inline base64.
        String refusalText = null;
        if (response != null) {
            for (JsonNode part : response.path("candidates").path(0).path("content").path("parts")) {
                JsonNode inline = part.path("inlineData");
                String data = inline.path("data").asText("");
                if (!data.isEmpty()) {
                    String mime = inline.path("mimeType").asText("image/png");
                    return new GeneratedImage(Base64.getDecoder().decode(data), mime);
                }
                if (part.hasNonNull("text")) {
                    refusalText = part.path("text").asText();
                }
            }
        }
        throw new IllegalStateException(refusalText != null && !refusalText.isBlank()
                ? "Gemini did not return an image: " + shorten(refusalText)
                : "Gemini did not return an image. Try rephrasing the description.");
    }

    /**
     * The fallback that carries most image generation, since free Gemini keys
     * get zero image quota. Works with no key at all; a key simply lifts the
     * anonymous rate limit, so it stays optional.
     */
    private GeneratedImage pollinations(String prompt) {
        String encoded = URLEncoder.encode(prompt, StandardCharsets.UTF_8).replace("+", "%20");
        byte[] bytes = http.get()
                .uri(URI.create("https://image.pollinations.ai/prompt/" + encoded
                        + "?width=1024&height=1024&nologo=true"))
                .headers(h -> {
                    if (!pollinationsKey.isBlank()) {
                        h.setBearerAuth(pollinationsKey);
                    }
                })
                .retrieve()
                .body(byte[].class);
        if (bytes == null || bytes.length < 1000) {
            throw new IllegalStateException("The image service returned no image — try again in a moment.");
        }
        return new GeneratedImage(bytes, "image/jpeg");
    }

    private static String shorten(String text) {
        return text.length() <= 200 ? text : text.substring(0, 200) + "…";
    }
}
