package com.sahayak.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.common.RateLimiter;
import com.sahayak.monitoring.ProviderException;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.core.Authentication;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.TimeoutException;

@RestController
@RequestMapping("/api")
@Validated
public class ChatController {

    private static final Logger log = LoggerFactory.getLogger(ChatController.class);

    public record ChatRequest(
            // blank is allowed only when attachments are present (checked below)
            @Size(max = 8000) String message,
            @Size(max = 64) @Pattern(regexp = "[A-Za-z0-9._-]*") String conversationId,
            @Size(max = 20) @Pattern(regexp = "[a-z]*") String provider,
            // true only from hands-free voice mode, where the reply is read
            // aloud and must stay short and speakable
            Boolean voice,
            @Size(max = 5) List<Long> attachmentIds) {
    }

    public record ChatResponse(String reply, String brain) {
    }

    private final AgentService agentService;
    private final RateLimiter rateLimiter;
    private final ObjectMapper objectMapper;

    public ChatController(AgentService agentService, RateLimiter rateLimiter, ObjectMapper objectMapper) {
        this.agentService = agentService;
        this.rateLimiter = rateLimiter;
        this.objectMapper = objectMapper;
    }

    @PostMapping("/chat")
    public ChatResponse chat(@Validated @RequestBody ChatRequest request, Authentication authentication) {
        var user = checkedUser(authentication);
        requireContent(request);
        var result = agentService.chat(
                user, conversationRef(request), request.message(), request.provider(),
                Boolean.TRUE.equals(request.voice()), request.attachmentIds());
        return new ChatResponse(result.reply(), result.brain());
    }

    /**
     * Streaming chat: the reply arrives token by token as Server-Sent Events —
     * "token" events carry a JSON-encoded string, then one "done" event.
     * Errors mid-stream become a single "error" event instead of a broken response.
     */
    @PostMapping(value = "/chat/stream", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    public Flux<ServerSentEvent<String>> chatStream(@Validated @RequestBody ChatRequest request,
                                                    Authentication authentication) {
        var user = checkedUser(authentication);
        requireContent(request);
        var streamReply = agentService.chatStream(user, conversationRef(request), request.message(),
                request.provider(), Boolean.TRUE.equals(request.voice()), request.attachmentIds());
        // The engine's name goes out at once, before it has written a word. That
        // opens the connection: a proxy that hears nothing for about 100 seconds
        // hangs up, and a long job (search, then draw a picture) writes no words
        // for a while. If another engine took over meanwhile, its name follows
        // just before the first word, and the page shows the latest one.
        String askedFirst = streamReply.brain().get();
        var wordsStarted = new java.util.concurrent.atomic.AtomicBoolean(false);
        return Flux.just(brainEvent(askedFirst))
                .concatWith(streamReply.stream().concatMap(token -> {
                    var tokenEvent = ServerSentEvent.builder(json(token)).event("token").build();
                    String answering = streamReply.brain().get();
                    return wordsStarted.compareAndSet(false, true) && !answering.equals(askedFirst)
                            ? Flux.just(brainEvent(answering), tokenEvent)
                            : Flux.just(tokenEvent);
                }))
                .concatWith(Flux.just(ServerSentEvent.builder("\"done\"").event("done").build()))
                .onErrorResume(e -> {
                    String message;
                    if (e instanceof ResponseStatusException refused && refused.getReason() != null) {
                        // e.g. a failover that landed on a shared key after today's
                        // allowance ran out: the limit message says what to do
                        message = refused.getReason();
                    } else if (e instanceof ProviderException providerError) {
                        // already classified, counted and logged by ProviderHealthService
                        message = providerError.friendlyMessage();
                    } else if (e instanceof TimeoutException) {
                        log.warn("Streaming chat timed out waiting for the AI provider");
                        message = "The AI took too long to respond. Please try again.";
                    } else {
                        log.error("Streaming chat failed", e);
                        message = "The AI service returned an error. Check the server logs "
                                + "(commonly: an invalid API key or no credit for the selected AI provider).";
                    }
                    return Flux.just(ServerSentEvent.builder(json(message)).event("error").build());
                });
    }

    /** "This engine is answering", shown as a small tag under the reply. */
    private ServerSentEvent<String> brainEvent(String label) {
        return ServerSentEvent.builder(jsonObject(java.util.Map.of("brain", label))).event("meta").build();
    }

    private AuthenticatedUser checkedUser(Authentication authentication) {
        var user = AuthenticatedUser.from(authentication);
        if (!rateLimiter.allow(user.id())) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "You are sending messages too quickly — wait a minute and try again.");
        }
        return user;
    }

    /** A message may be blank only when it carries attachments. */
    private static void requireContent(ChatRequest request) {
        boolean blankText = request.message() == null || request.message().isBlank();
        boolean noFiles = request.attachmentIds() == null || request.attachmentIds().isEmpty();
        if (blankText && noFiles) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "message must not be blank");
        }
    }

    private static String conversationRef(ChatRequest request) {
        return (request.conversationId() == null || request.conversationId().isBlank())
                ? "default"
                : request.conversationId();
    }

    /** JSON-encodes a token so newlines survive the SSE wire format intact. */
    private String json(String value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "\"\"";
        }
    }

    /** Serializes a small map as a JSON object for structured SSE events. */
    private String jsonObject(java.util.Map<String, String> value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception e) {
            return "{}";
        }
    }
}
