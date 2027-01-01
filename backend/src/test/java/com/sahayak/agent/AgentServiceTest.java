package com.sahayak.agent;

import com.sahayak.activity.ActivityService;
import com.sahayak.agent.ProviderAccessService.ResolvedProvider;
import com.sahayak.attachments.AttachmentService;
import com.sahayak.attachments.DocumentTextService;
import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.auth.User;
import com.sahayak.auth.UserRepository;
import com.sahayak.conversations.ConversationRepository;
import com.sahayak.conversations.ConversationService;
import com.sahayak.images.ImageGenerationService;
import com.sahayak.integrations.ConnectionService;
import com.sahayak.integrations.composio.ComposioService;
import com.sahayak.integrations.email.EmailService;
import com.sahayak.integrations.github.GitHubService;
import com.sahayak.integrations.google.GoogleCalendarService;
import com.sahayak.integrations.linkedin.LinkedInService;
import com.sahayak.integrations.messaging.TelegramService;
import com.sahayak.integrations.messaging.WebhookService;
import com.sahayak.keys.UserAiKeyService;
import com.sahayak.mcp.McpToolService;
import com.sahayak.monitoring.ProviderHealthService;
import com.sahayak.notes.AgentNoteRepository;
import com.sahayak.tasks.ScheduledTask;
import com.sahayak.tasks.ScheduledTaskRepository;
import com.sahayak.tasks.TaskRunner;
import com.sahayak.usage.UsageService;
import com.sahayak.web.WebTools;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.InMemoryChatMemoryRepository;
import org.springframework.ai.chat.memory.MessageWindowChatMemory;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.server.ResponseStatusException;
import reactor.core.publisher.Flux;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anySet;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * What happens to a message when AI engines fail half-way through it.
 *
 * The engines are pretend ones that follow a script. Everything around them is
 * real: the chat client, the tools, the saved chat and the task runner.
 */
class AgentServiceTest {

    private static final AuthenticatedUser RAVI = new AuthenticatedUser(7L, "ravi@example.com", "Ravi");
    private static final String OUT_OF_QUOTA = "429 quota exceeded";

    /** What a pretend engine does with the tools it is given: returns its answer, or throws. */
    private interface Script {
        String run(Map<String, ToolCallback> tools);
    }

    private final ProviderAccessService access = mock(ProviderAccessService.class);
    private final ConnectionService connections = mock(ConnectionService.class);
    private final ConversationRepository conversations = mock(ConversationRepository.class);
    private final InMemoryChatMemoryRepository savedChats = new InMemoryChatMemoryRepository();
    private final TelegramService telegram = mock(TelegramService.class);
    private final ProviderHealthService health = new ProviderHealthService();
    private final UsageService usage = mock(UsageService.class);
    private final AgentService agent = agentUsing(access);

    @BeforeEach
    void raviHasTelegramConnected() {
        when(connections.telegramConfig(7L))
                .thenReturn(Optional.of(new ConnectionService.TelegramConfig("bot", "chat")));
    }

    private AgentService agentUsing(ProviderAccessService engines) {
        return new AgentService(usage, engines, mock(ScheduledTaskRepository.class), mock(AgentNoteRepository.class),
                connections, new ConversationService(conversations, savedChats, mock(JdbcTemplate.class)),
                mock(EmailService.class), mock(LinkedInService.class), mock(GitHubService.class),
                mock(GoogleCalendarService.class), mock(ComposioService.class), telegram, mock(WebhookService.class),
                mock(WebTools.class), health, mock(ActivityService.class), mock(AttachmentService.class),
                mock(DocumentTextService.class), mock(ImageGenerationService.class), mock(McpToolService.class));
    }

    private ChatClient clientFor(Script script) {
        ChatModel model = new ChatModel() {
            @Override
            public ChatResponse call(Prompt prompt) {
                Map<String, ToolCallback> tools = prompt.getOptions() instanceof ToolCallingChatOptions options
                        ? options.getToolCallbacks().stream()
                                .collect(Collectors.toMap(t -> t.getToolDefinition().name(), t -> t))
                        : Map.of();
                return new ChatResponse(List.of(new Generation(new AssistantMessage(script.run(tools)))));
            }

            @Override
            public Flux<ChatResponse> stream(Prompt prompt) {
                return Flux.defer(() -> Flux.just(call(prompt)));
            }
        };
        var memory = MessageWindowChatMemory.builder().chatMemoryRepository(savedChats).maxMessages(30).build();
        return ChatClient.builder(model).defaultAdvisors(MessageChatMemoryAdvisor.builder(memory).build()).build();
    }

    private ResolvedProvider engine(String id, Script script) {
        return new ResolvedProvider(id, id, "model", clientFor(script), id, true, false, false);
    }

    /** The first engine gets the message; the others are the backups, in order. */
    private void engines(ResolvedProvider first, ResolvedProvider... backups) {
        when(access.resolve(eq(7L), any())).thenReturn(first);
        when(access.resolveForTask(eq(7L), any())).thenReturn(first);
        var next = when(access.failoverFor(eq(7L), anySet(), anyBoolean()));
        for (ResolvedProvider backup : backups) {
            next = next.thenReturn(Optional.of(backup));
        }
        next.thenReturn(Optional.empty());
    }

    private static final Script SENDS_THEN_FAILS = tools -> {
        tools.get("sendTelegramMessage").call("{\"text\":\"Dinner at 8\"}");
        throw new RuntimeException(OUT_OF_QUOTA);
    };
    private static final Script SENDS_AND_ANSWERS = tools -> {
        tools.get("sendTelegramMessage").call("{\"text\":\"Dinner at 8\"}");
        return "Sent!";
    };

    private static final Script FAILS = tools -> {
        throw new RuntimeException(OUT_OF_QUOTA);
    };

    private void verifySentOnce() {
        verify(telegram, times(1)).send(anyString(), anyString(), anyString());
    }

    /** The engine sends the message, then dies before its closing words. The next engine must not send it again. */
    @Test
    void aMessageIsNotSentTwiceWhenTheEngineFailsAfterwards() {
        engines(engine("groq", SENDS_THEN_FAILS), engine("gemini", SENDS_AND_ANSWERS));

        var reply = agent.chat(RAVI, "default", "yes, send it", "groq", false, List.of());

        verifySentOnce();
        assertTrue(reply.reply().contains("Message sent on Telegram"), "say what was done: " + reply.reply());
    }

    @Test
    void theSameIsTrueForTypedChatWhichStreams() {
        engines(engine("groq", SENDS_THEN_FAILS), engine("gemini", SENDS_AND_ANSWERS));

        String reply = String.join("", agent.chatStream(RAVI, "default", "yes, send it", "groq", false, List.of())
                .stream().collectList().block());

        verifySentOnce();
        assertTrue(reply.contains("Message sent on Telegram"), "say what was done: " + reply);
    }

    /**
     * What was done must also be in the saved chat. Otherwise Ravi's next message
     * ("thanks!") looks to the engine as if nothing had been sent yet.
     */
    @Test
    void theNextMessageKnowsWhatWasAlreadyDone() {
        engines(engine("groq", SENDS_THEN_FAILS), engine("gemini", SENDS_AND_ANSWERS));

        agent.chat(RAVI, "voice", "yes, send it", "groq", true, List.of());
        agent.chatStream(RAVI, "typed", "yes, send it", "groq", false, List.of()).stream().collectList().block();

        for (String key : List.of("u7:voice", "u7:typed")) {
            List<Message> chat = savedChats.findByConversationId(key);
            assertEquals(2, chat.size(), "one question and one answer in " + key);
            assertTrue(chat.get(1).getText().contains("Message sent on Telegram"), key + ": " + chat.get(1).getText());
        }
    }

    /** Looking something up harms nobody, so the next engine may still take over. */
    @Test
    void lookingSomethingUpDoesNotStopTheNextEngine() {
        engines(engine("groq", tools -> {
            tools.get("listNotes").call("{}");
            throw new RuntimeException(OUT_OF_QUOTA);
        }), engine("gemini", tools -> "You have no notes."));

        var reply = agent.chat(RAVI, "default", "what are my notes", "groq", false, List.of());

        assertEquals("You have no notes.", reply.reply());
    }

    /** A post goes out at 6 PM, then the engine fails. Running the task again at 6:30 would post it twice. */
    @Test
    void aScheduledTaskThatAlreadySentSomethingIsNotRunAgain() {
        engines(engine("gemini", tools -> {
            tools.get("sendTelegramMessage").call("{\"text\":\"Good morning\"}");
            throw new java.util.NoSuchElementException("No value present");
        }));
        ScheduledTask task = new ScheduledTask();
        task.setId(5L);
        task.setUserId(7L);
        task.setInstruction("Send good morning on Telegram");
        task.setRunAt(LocalDateTime.now());
        task.setStatus(ScheduledTask.Status.PENDING);

        runDue(task);

        assertEquals(ScheduledTask.Status.FAILED, task.getStatus(), "must not go back to waiting");
        assertEquals(0, task.getRetries());
        assertTrue(task.getResult().contains("Message sent on Telegram"), "say what was done: " + task.getResult());
    }

    private void runDue(ScheduledTask task) {
        ScheduledTaskRepository tasks = mock(ScheduledTaskRepository.class);
        when(tasks.findByStatusAndRunAtLessThanEqual(eq(ScheduledTask.Status.PENDING), any())).thenReturn(List.of(task));
        when(tasks.transition(any(), any(), any(), any())).thenReturn(1);
        User owner = new User();
        owner.setId(7L);
        owner.setEmail("ravi@example.com");
        owner.setDisplayName("Ravi");
        UserRepository users = mock(UserRepository.class);
        when(users.findById(7L)).thenReturn(Optional.of(owner));
        new TaskRunner(tasks, users, agent).runDueTasks();
    }

    /** "No such conversation" is Sahayak's own answer. It must not mark an engine as broken for everyone. */
    @Test
    void aDeletedChatIsNotBlamedOnTheEngine() {
        AtomicInteger asked = new AtomicInteger();
        Script counts = tools -> "answer " + asked.incrementAndGet();
        engines(engine("groq", counts), engine("gemini", counts));
        when(conversations.findByIdAndUserId(99L, 7L)).thenReturn(Optional.empty());

        var e = assertThrows(ResponseStatusException.class,
                () -> agent.chat(RAVI, "99", "hello again", "groq", false, List.of()));

        assertEquals(HttpStatus.NOT_FOUND, e.getStatusCode());
        assertEquals(0, asked.get(), "no engine should be asked at all");
        assertTrue(health.usable("groq") && health.usable("gemini"), "both engines are still healthy");
    }

    /** Two engines fail and a third answers: the chat must show one question and one answer. */
    @Test
    void theQuestionIsSavedOnceHoweverManyEnginesTry() {
        engines(engine("groq", FAILS), engine("gemini", FAILS), engine("cohere", tools -> "Paris"));

        agent.chat(RAVI, "default", "what is the capital of France", "groq", false, List.of());

        List<String> chat = savedChats.findByConversationId("u7:default").stream().map(Message::getText).toList();
        assertEquals(List.of("what is the capital of France", "Paris"), chat);
    }

    /**
     * Ravi's own key had a hiccup, so Auto picks a shared engine, but his shared
     * messages for today are used up. His own key must get a try before he is refused.
     */
    @Test
    void withNoSharedMessagesLeftYourOwnKeyStillGetsATry() {
        var registry = mock(AiModelRegistry.class);
        when(registry.has("groq")).thenReturn(true);
        when(registry.clientOf("groq")).thenReturn(clientFor(tools -> "from the shared key"));
        var factory = mock(ChatClientFactory.class);
        when(factory.known(anyString())).thenReturn(true);
        when(factory.toolCapable(anyString())).thenReturn(true);
        var keys = mock(UserAiKeyService.class);
        when(keys.providersOf(7L)).thenReturn(Set.of("mistral"));
        when(keys.clientFor(7L, "mistral")).thenReturn(Optional.of(clientFor(tools -> "from Ravi's own key")));
        health.failure("mistral:u7", "Mistral", new RuntimeException(OUT_OF_QUOTA));
        when(usage.enabled()).thenReturn(true);
        when(usage.hasRemaining(7L)).thenReturn(false);
        when(usage.wallMessage(anyBoolean())).thenReturn("limit reached");
        var realRouting = new ProviderAccessService(registry, factory, keys, mock(OllamaService.class), health, "", "");

        var reply = agentUsing(realRouting)
                .chat(RAVI, "default", "what is the capital of France and why", "auto", false, List.of());

        assertEquals("from Ravi's own key", reply.reply());
    }
}
