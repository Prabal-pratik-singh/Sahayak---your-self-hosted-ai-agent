package com.sahayak.agent;

import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class AiConfigTest {

    /**
     * Every server key must belong to an engine the factory can build. A key
     * for an engine that no longer exists (GitHub Models was retired) used to
     * stop the whole server from starting.
     */
    @Test
    void everyServerKeyBelongsToAKnownEngine() {
        var factory = mock(ChatClientFactory.class);
        when(factory.create(anyString(), anyString())).thenAnswer(call -> {
            String id = call.getArgument(0);
            if (!ChatClientFactory.KNOWN_IDS.contains(id)) {
                throw new IllegalArgumentException("Unknown AI provider '" + id + "'.");
            }
            return mock(ChatClient.class);
        });

        assertDoesNotThrow(() -> new AiConfig().aiModelRegistry(factory,
                "k", "k", "k", "k", "k", "k", "k", "k", "k", ""));
    }
}
