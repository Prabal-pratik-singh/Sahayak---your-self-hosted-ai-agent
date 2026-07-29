package com.sahayak.voice;

import com.fasterxml.jackson.databind.JsonNode;
import com.sahayak.keys.UserAiKeyService;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;
import org.springframework.web.server.ResponseStatusException;

/**
 * Server-side speech-to-text via Whisper on Groq's free tier — far more
 * accurate than the browser's built-in recognition (the source of the
 * "voice mode misreads me" complaints), and it works in every browser.
 *
 * Key resolution follows BYOK: the user's own Groq key wins, the server's
 * key is the fallback. No key at all → the frontend quietly stays on the
 * browser's recognition instead.
 */
@Service
public class TranscriptionService {

    private static final String TRANSCRIBE_URL = "https://api.groq.com/openai/v1/audio/transcriptions";

    private final RestClient http;
    private final UserAiKeyService userKeys;
    private final String serverGroqKey;
    private final String whisperModel;

    public TranscriptionService(RestClient.Builder restClientBuilder,
                                UserAiKeyService userKeys,
                                @Value("${app.groq.api-key:}") String serverGroqKey,
                                @Value("${app.groq.whisper-model:whisper-large-v3-turbo}") String whisperModel) {
        this.http = restClientBuilder.build();
        this.userKeys = userKeys;
        this.serverGroqKey = serverGroqKey;
        this.whisperModel = whisperModel;
    }

    /** Can THIS user transcribe here? (their own Groq key, or the server's) */
    public boolean availableFor(Long userId) {
        return !serverGroqKey.isBlank() || userKeys.hasKey(userId, "groq");
    }

    /**
     * Turns a short audio clip into text. {@code language} is an optional
     * two-letter hint ("en", "hi") that improves accuracy; blank = auto.
     */
    public String transcribe(Long userId, byte[] audio, String filename, String language) {
        String key = userKeys.rawKey(userId, "groq").orElse(serverGroqKey);
        if (key.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Voice transcription needs a Groq key (free) — the server owner can set GROQ_API_KEY, "
                            + "or add your own in Settings → AI engine keys.");
        }

        MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
        form.add("file", new ByteArrayResource(audio) {
            @Override
            public String getFilename() {
                return filename; // the extension tells Whisper the container format
            }
        });
        form.add("model", whisperModel);
        form.add("response_format", "json");
        if (language != null && language.matches("[a-z]{2}")) {
            form.add("language", language);
        }

        try {
            JsonNode response = http.post()
                    .uri(TRANSCRIBE_URL)
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + key)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(form)
                    .retrieve()
                    .body(JsonNode.class);
            return response != null ? response.path("text").asText("").strip() : "";
        } catch (RestClientResponseException e) {
            String body = e.getResponseBodyAsString();
            throw new ResponseStatusException(HttpStatus.BAD_GATEWAY,
                    "Transcription failed (" + e.getStatusCode() + "): "
                            + (body.length() <= 200 ? body : body.substring(0, 200) + "…"));
        }
    }
}
