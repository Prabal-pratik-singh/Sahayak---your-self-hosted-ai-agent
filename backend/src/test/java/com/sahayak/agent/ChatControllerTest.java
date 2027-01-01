package com.sahayak.agent;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.common.RateLimiter;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.codec.ServerSentEvent;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** What the browser receives on the streaming endpoint. */
class ChatControllerTest {

    private final AgentService agentService = mock(AgentService.class);
    private final ChatController controller =
            new ChatController(agentService, new RateLimiter(100), new ObjectMapper());
    private final Authentication auth = new UsernamePasswordAuthenticationToken(
            new AuthenticatedUser(7L, "a@b.com", "A"), null, List.of());

    private List<ServerSentEvent<String>> events(AgentService.StreamReply reply) {
        when(agentService.chatStream(any(), any(), any(), any(), anyBoolean(), any())).thenReturn(reply);
        var request = new ChatController.ChatRequest("hello", null, null, null, null);
        return controller.chatStream(request, auth).collectList().block();
    }

    /**
     * A failover can land on a shared key when today's allowance is already
     * spent. The person must see the limit message (which tells them what to
     * do), not a generic "the AI service returned an error".
     */
    @Test
    void hittingTheDailyLimitMidStreamShowsTheLimitMessage() {
        var walled = new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                "You've used today's 40 shared messages.");

        var events = events(new AgentService.StreamReply(() -> "Groq · gpt-oss", Flux.error(walled)));

        var last = events.get(events.size() - 1);
        assertEquals("error", last.event());
        assertTrue(last.data().contains("today's 40 shared messages"), last.data());
    }

    /** After a failover the tag under the reply must name the engine that actually wrote it. */
    @Test
    void theEngineTagNamesTheEngineThatReallyAnswered() {
        var answering = new AtomicReference<>("Groq · gpt-oss");
        // the first engine fails and the second takes over BEFORE any word is sent
        Flux<String> words = Flux.defer(() -> {
            answering.set("Gemini · gemini-2.5-flash");
            return Flux.just("Hi", "!");
        });

        var events = events(new AgentService.StreamReply(answering::get, words));

        assertEquals("meta", events.get(0).event());
        assertTrue(events.get(0).data().contains("Gemini"), events.get(0).data());
        assertEquals(1, events.stream().filter(e -> "meta".equals(e.event())).count(), "one tag per reply");
        assertEquals(List.of("meta", "token", "token", "done"),
                events.stream().map(ServerSentEvent::event).toList());
    }
}
