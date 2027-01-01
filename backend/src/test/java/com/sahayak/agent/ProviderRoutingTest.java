package com.sahayak.agent;

import com.sahayak.keys.UserAiKeyService;
import com.sahayak.monitoring.ProviderHealthService;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * What the smart router hands to the tiny local brain.
 *
 * isSimple() == true means "a 3B model answering in one or two sentences is
 * fine here". Getting that wrong is not a performance detail: a person saying
 * they feel hopeless must never be met with a two-line greeting-bot reply.
 */
class ProviderRoutingTest {

    private void tiny(String message) {
        assertTrue(ProviderAccessService.isSimple(message),
                () -> "should stay on the free local brain: \"" + message + "\"");
    }

    private void fullEngine(String message) {
        assertFalse(ProviderAccessService.isSimple(message),
                () -> "should escalate to the full engine: \"" + message + "\"");
    }

    @Test
    void smallTalkStaysOnTheFreeLocalBrain() {
        tiny("hi");
        tiny("hello there");
        tiny("good morning");
        tiny("how are you");
        tiny("kaise ho");
        tiny("thanks!");
    }

    @Test
    void feelingsGoToTheFullEngine() {
        fullEngine("i feel really stuck lately");
        fullEngine("I am feeling sad today");
        fullEngine("i'm so lonely");
        fullEngine("been very anxious this week");
        fullEngine("i am depressed");
        fullEngine("everything feels hopeless");
        fullEngine("my grandfather died last month");
        fullEngine("going through a breakup");
    }

    @Test
    void philosophyGoesToTheFullEngine() {
        fullEngine("what makes life meaningful");
        fullEngine("is there free will");
        fullEngine("tell me your philosophy of happiness");
        fullEngine("does god exist");
        fullEngine("what is consciousness");
        fullEngine("is morality objective");
    }

    /** Word stems must cover their endings — \\b(philosoph)\\b never matches "philosophy". */
    @Test
    void wordStemsMatchTheirLongerForms() {
        fullEngine("philosophy");
        fullEngine("depression");
        fullEngine("anxiety");
        fullEngine("grieving");
        fullEngine("motivation");
        fullEngine("confused");
        fullEngine("ethics");
        fullEngine("existential");
        fullEngine("inspiring");
        fullEngine("regretting it");
    }

    /**
     * A user with their own key must not be charged for "hi" just because the
     * free local brain is down: the quick lane runs on the SERVER's Groq key.
     */
    @Test
    void ownKeyUsersSkipTheSharedQuickLaneWhenLocalIsDown() {
        var factory = mock(ChatClientFactory.class);
        var userKeys = mock(UserAiKeyService.class);
        var ollama = mock(OllamaService.class);
        var health = mock(ProviderHealthService.class);
        when(ollama.available()).thenReturn(false);
        when(userKeys.providersOf(7L)).thenReturn(Set.of("groq"));
        when(userKeys.clientFor(7L, "groq")).thenReturn(Optional.of(mock(ChatClient.class)));
        when(factory.known("groq")).thenReturn(true);
        when(factory.toolCapable("groq")).thenReturn(true);
        when(health.usable(anyString())).thenReturn(true);
        when(health.avgMillis(anyString(), anyLong())).thenReturn(1000L);
        var access = new ProviderAccessService(mock(AiModelRegistry.class), factory, userKeys, ollama, health,
                "server-groq-key", "openai/gpt-oss-20b");

        var lane = access.resolveAuto(7L, "hi", false);

        assertEquals("groq", lane.id());
        assertFalse(lane.drawsOnServerPool(), "their own key — must not count against the shared allowance");
    }

    /**
     * User 7 has their own Mistral key (it just failed: out of credit); the
     * server has Gemini (also failing) and Groq (healthy).
     */
    private ProviderAccessService accessWithOneBrokenOwnKey(ProviderHealthService health) {
        var registry = mock(AiModelRegistry.class);
        var factory = mock(ChatClientFactory.class);
        var userKeys = mock(UserAiKeyService.class);
        when(userKeys.providersOf(7L)).thenReturn(Set.of("mistral"));
        when(userKeys.clientFor(7L, "mistral")).thenReturn(Optional.of(mock(ChatClient.class)));
        for (String id : List.of("gemini", "groq")) {
            when(registry.has(id)).thenReturn(true);
            when(registry.clientOf(id)).thenReturn(mock(ChatClient.class));
        }
        when(factory.known(anyString())).thenReturn(true);
        when(factory.toolCapable(anyString())).thenReturn(true);
        when(health.usable(anyString())).thenReturn(true);
        when(health.usable("mistral:u7")).thenReturn(false);
        when(health.usable("gemini")).thenReturn(false);
        when(health.avgMillis(anyString(), anyLong())).thenReturn(1000L);
        return new ProviderAccessService(registry, factory, userKeys, mock(OllamaService.class), health,
                "", "openai/gpt-oss-20b");
    }

    /** A key that keeps failing must not be asked first on every message just because it's yours. */
    @Test
    void autoPrefersAHealthyEngineOverTheUsersOwnBrokenKey() {
        var access = accessWithOneBrokenOwnKey(mock(ProviderHealthService.class));

        var lane = access.resolveAuto(7L, "what is the capital of France and why", false);

        assertEquals("groq", lane.id());
    }

    /** One slow reply is no reason to move someone onto the shared keys, which cost them daily messages. */
    @Test
    void oneSlowReplyDoesNotMoveYouOffYourOwnKey() {
        var health = new ProviderHealthService();
        var registry = mock(AiModelRegistry.class);
        when(registry.has("groq")).thenReturn(true);
        when(registry.clientOf("groq")).thenReturn(mock(ChatClient.class));
        var factory = mock(ChatClientFactory.class);
        when(factory.known(anyString())).thenReturn(true);
        when(factory.toolCapable(anyString())).thenReturn(true);
        var userKeys = mock(UserAiKeyService.class);
        when(userKeys.providersOf(7L)).thenReturn(Set.of("gemini"));
        when(userKeys.clientFor(7L, "gemini")).thenReturn(Optional.of(mock(ChatClient.class)));
        var access = new ProviderAccessService(registry, factory, userKeys, mock(OllamaService.class), health, "", "");

        health.failure("gemini:u7", "Gemini", new java.util.concurrent.TimeoutException("too slow"));

        assertEquals("gemini", access.resolveAuto(7L, "what is the capital of France and why", false).id());
    }

    /** The backup after a failure is the healthiest engine left, not simply the next one in the list. */
    @Test
    void failoverPicksAHealthyEngine() {
        var access = accessWithOneBrokenOwnKey(mock(ProviderHealthService.class));

        var backup = access.failoverFor(7L, "mistral", false);

        assertTrue(backup.isPresent());
        assertEquals("groq", backup.get().id());
    }

    @Test
    void questionsAndActionsStillEscalate() {
        fullEngine("what's the weather in Delhi?");
        fullEngine("post this on LinkedIn");
        fullEngine("remind me in 2 hours");
        fullEngine("how many commits do I have");
    }

    /**
     * The regression that forced the allowlist rewrite: naming a topic with no
     * question word, a typo, or a Hinglish phrasing used to slip past the
     * keyword denylist and land on the 3B brain, which answered in two vague
     * lines. Unrecognised messages must default HEAVY.
     */
    @Test
    void topicsWithoutQuestionWordsStillEscalate() {
        fullEngine("spring boot");
        fullEngine("tel me abut spring boot");      // typo
        fullEngine("spring boot roadmap");
        fullEngine("spring boot interview questions");
        fullEngine("spring boot ke bare me batao"); // Hinglish
        fullEngine("teach me spring boot");
    }

    @Test
    void strungTogetherChitChatStaysLocal() {
        tiny("ok thanks");
        tiny("thank you so much bro");
        tiny("good morning sahayak");
        tiny("ok bye, take care!");
    }

    /** A greeting glued to a real request is a real request. */
    @Test
    void chitChatWithARealQuestionAttachedEscalates() {
        fullEngine("hi, what is spring boot");
        fullEngine("ok cancel the task");
    }

    @Test
    void longMessagesAreNeverSimple() {
        fullEngine("a".repeat(400));
    }
}
