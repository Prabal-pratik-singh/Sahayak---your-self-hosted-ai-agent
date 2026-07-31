package com.sahayak.keys;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.sahayak.auth.AuthenticatedUser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.Instant;
import java.util.Base64;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * One-click "Connect OpenRouter" — the only AI provider that lets a user hand a
 * third-party app a key for their OWN account by signing in, instead of copying
 * one out of a dashboard. The key that comes back spends the user's credits and
 * is stored exactly like a pasted BYOK key.
 *
 * PKCE, so the authorization code is useless to anyone who intercepts it: we
 * keep the verifier server-side and only ever put its hash in the URL.
 */
@RestController
@RequestMapping("/api/keys/openrouter")
public class OpenRouterAuthController {

    private static final Logger log = LoggerFactory.getLogger(OpenRouterAuthController.class);
    private static final Duration STATE_LIFETIME = Duration.ofMinutes(10);
    private static final String AUTH_URL = "https://openrouter.ai/auth";
    private static final String EXCHANGE_URL = "https://openrouter.ai/api/v1/auth/keys";

    @JsonIgnoreProperties(ignoreUnknown = true)
    private record KeyResponse(String key) {
    }

    private record PendingState(Long userId, String codeVerifier, Instant createdAt) {
    }

    private final ConcurrentHashMap<String, PendingState> pendingStates = new ConcurrentHashMap<>();
    private final SecureRandom random = new SecureRandom();

    private final RestClient http;
    private final UserAiKeyService keys;
    private final String baseUrl;
    private final String frontendUrl;

    public OpenRouterAuthController(RestClient.Builder restClientBuilder,
                                    UserAiKeyService keys,
                                    @Value("${app.base-url:http://localhost:8080}") String baseUrl,
                                    @Value("${app.frontend-url:http://localhost:5173}") String frontendUrl) {
        this.http = restClientBuilder.build();
        this.keys = keys;
        this.baseUrl = baseUrl;
        this.frontendUrl = frontendUrl;
    }

    @GetMapping("/authorize")
    public Map<String, String> authorize(Authentication authentication) {
        purgeOldStates();
        var user = AuthenticatedUser.from(authentication);

        String state = randomUrlSafe(24);
        String verifier = randomUrlSafe(32); // 43 chars once encoded — within PKCE's 43..128
        pendingStates.put(state, new PendingState(user.id(), verifier, Instant.now()));

        // state travels in the PATH, not a query parameter: OpenRouter appends
        // "?code=..." to whatever callback_url it is given, and a callback that
        // already carried a query string would come back malformed.
        String callback = baseUrl + "/api/keys/openrouter/callback/" + state;
        String url = AUTH_URL
                + "?callback_url=" + encode(callback)
                + "&code_challenge=" + encode(challengeOf(verifier))
                + "&code_challenge_method=S256";
        return Map.of("url", url);
    }

    /** OpenRouter sends the browser back here; public, but only accepts states we issued. */
    @GetMapping("/callback/{state}")
    public ResponseEntity<Void> callback(@PathVariable String state,
                                         @RequestParam(required = false) String code) {
        PendingState pending = pendingStates.remove(state);
        if (pending == null || pending.createdAt().isBefore(Instant.now().minus(STATE_LIFETIME))) {
            return redirectToApp("error", "That OpenRouter sign-in expired. Please try again.");
        }
        if (code == null || code.isBlank()) {
            return redirectToApp("error", "OpenRouter sign-in was cancelled.");
        }
        try {
            KeyResponse response = http.post()
                    .uri(EXCHANGE_URL)
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(Map.of(
                            "code", code,
                            "code_verifier", pending.codeVerifier(),
                            "code_challenge_method", "S256"))
                    .retrieve()
                    .body(KeyResponse.class);

            if (response == null || response.key() == null || response.key().isBlank()) {
                log.warn("OpenRouter returned no key for user {}", pending.userId());
                return redirectToApp("error", "OpenRouter did not return a key. Please try again.");
            }
            // Same path as a pasted key: verified against the provider, then
            // stored encrypted for this user only.
            keys.save(pending.userId(), "openrouter", response.key());
            log.info("User {} connected OpenRouter by sign-in", pending.userId());
            return redirectToApp("connected", "openrouter");
        } catch (Exception e) {
            log.error("OpenRouter sign-in failed for user {}", pending.userId(), e);
            return redirectToApp("error", "Could not finish connecting OpenRouter: " + e.getMessage());
        }
    }

    private String randomUrlSafe(int bytes) {
        byte[] buffer = new byte[bytes];
        random.nextBytes(buffer);
        return Base64.getUrlEncoder().withoutPadding().encodeToString(buffer);
    }

    private static String challengeOf(String verifier) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(verifier.getBytes(StandardCharsets.US_ASCII));
            return Base64.getUrlEncoder().withoutPadding().encodeToString(digest);
        } catch (Exception e) {
            throw new IllegalStateException("SHA-256 unavailable", e);
        }
    }

    private ResponseEntity<Void> redirectToApp(String param, String value) {
        String url = frontendUrl + "/?" + param + "=" + encode(value);
        return ResponseEntity.status(HttpStatus.FOUND).location(URI.create(url)).build();
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8);
    }

    private void purgeOldStates() {
        Instant cutoff = Instant.now().minus(STATE_LIFETIME);
        pendingStates.entrySet().removeIf(e -> e.getValue().createdAt().isBefore(cutoff));
    }
}
