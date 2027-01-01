package com.sahayak.agent;

import com.sahayak.activity.ActivityService;
import com.sahayak.attachments.AttachmentService;
import com.sahayak.attachments.DocumentTextService;
import com.sahayak.attachments.StoredFile;
import com.sahayak.auth.AuthenticatedUser;
import com.sahayak.conversations.ConversationService;
import com.sahayak.images.ImageGenerationService;
import com.sahayak.images.ImageTools;
import com.sahayak.integrations.ConnectionService;
import com.sahayak.integrations.composio.ComposioEmailTools;
import com.sahayak.integrations.composio.ComposioService;
import com.sahayak.integrations.email.EmailService;
import com.sahayak.integrations.email.EmailTools;
import com.sahayak.integrations.github.GitHubService;
import com.sahayak.integrations.github.GitHubTools;
import com.sahayak.integrations.google.GoogleCalendarService;
import com.sahayak.integrations.google.GoogleCalendarTools;
import com.sahayak.integrations.linkedin.LinkedInService;
import com.sahayak.integrations.linkedin.LinkedInTools;
import com.sahayak.integrations.messaging.MessagingTools;
import com.sahayak.integrations.messaging.TelegramService;
import com.sahayak.integrations.messaging.WebhookService;
import com.sahayak.integrations.Connection;
import com.sahayak.monitoring.AiErrorCategory;
import com.sahayak.monitoring.AiErrorClassifier;
import com.sahayak.monitoring.ProviderException;
import com.sahayak.monitoring.ProviderHealthService;
import com.sahayak.notes.AgentNote;
import com.sahayak.notes.AgentNoteRepository;
import com.sahayak.notes.MemoryTools;
import com.sahayak.tasks.ScheduledTask;
import com.sahayak.tasks.ScheduledTaskRepository;
import com.sahayak.tasks.SchedulerTools;
import com.sahayak.web.WebTools;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.content.Media;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Service;
import org.springframework.util.MimeTypeUtils;
import reactor.core.publisher.Flux;
import reactor.util.retry.Retry;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Supplier;
import java.util.stream.Collectors;

/**
 * Runs one agent turn for one user. Every user-scoped tool instance is
 * created fresh and bound to that user, so the model can only ever touch the
 * caller's own tasks, notes, mailbox and channels — a hard boundary, not a
 * prompt suggestion. WebTools is shared: it holds no user data.
 */
@Service
public class AgentService {

    private static final Logger log = LoggerFactory.getLogger(AgentService.class);

    private final ProviderAccessService access;
    private final ScheduledTaskRepository taskRepository;
    private final AgentNoteRepository noteRepository;
    private final ConnectionService connectionService;
    private final ConversationService conversationService;
    private final EmailService emailService;
    private final LinkedInService linkedInService;
    private final GitHubService gitHubService;
    private final GoogleCalendarService googleCalendarService;
    private final ComposioService composioService;
    private final TelegramService telegramService;
    private final WebhookService webhookService;
    private final WebTools webTools;
    private final ProviderHealthService health;
    private final ActivityService activityService;
    private final AttachmentService attachmentService;
    private final DocumentTextService documentTextService;
    private final ImageGenerationService imageGenerationService;
    private final com.sahayak.usage.UsageService usage;
    private final com.sahayak.mcp.McpToolService mcpToolService;

    public AgentService(com.sahayak.usage.UsageService usage,
                        ProviderAccessService access,
                        ScheduledTaskRepository taskRepository,
                        AgentNoteRepository noteRepository,
                        ConnectionService connectionService,
                        ConversationService conversationService,
                        EmailService emailService,
                        LinkedInService linkedInService,
                        GitHubService gitHubService,
                        GoogleCalendarService googleCalendarService,
                        ComposioService composioService,
                        TelegramService telegramService,
                        WebhookService webhookService,
                        WebTools webTools,
                        ProviderHealthService health,
                        ActivityService activityService,
                        AttachmentService attachmentService,
                        DocumentTextService documentTextService,
                        ImageGenerationService imageGenerationService,
                        com.sahayak.mcp.McpToolService mcpToolService) {
        this.access = access;
        this.taskRepository = taskRepository;
        this.noteRepository = noteRepository;
        this.connectionService = connectionService;
        this.conversationService = conversationService;
        this.emailService = emailService;
        this.linkedInService = linkedInService;
        this.gitHubService = gitHubService;
        this.googleCalendarService = googleCalendarService;
        this.composioService = composioService;
        this.telegramService = telegramService;
        this.webhookService = webhookService;
        this.webTools = webTools;
        this.health = health;
        this.activityService = activityService;
        this.attachmentService = attachmentService;
        this.documentTextService = documentTextService;
        this.imageGenerationService = imageGenerationService;
        this.usage = usage;
        this.mcpToolService = mcpToolService;
    }

    /** A finished turn: the reply text plus which brain (lane) answered it. */
    public record AgentReply(String reply, String brain) {
    }

    /**
     * A streaming turn. The brain label is read when the first token is about
     * to go out, not up front: a failover happens before any token, so by then
     * it names the engine that is really answering.
     */
    public record StreamReply(Supplier<String> brain, Flux<String> stream) {
    }

    /** @param provider AI provider id, "auto" for smart routing; null/blank = default */
    public AgentReply chat(AuthenticatedUser user, String conversationRef, String message, String provider,
                           boolean voice,
                           List<Long> attachmentIds) {
        List<StoredFile> files = attachmentService.fetchAll(user.id(), attachmentIds);
        var chosen = resolveLane(user.id(), provider, message, files);
        var resolved = routeForImages(user.id(), chosen, files);
        boolean charged = chargeAllowance(user, resolved, false);
        // No "X answered instead" preamble: the brain tag under every reply
        // already names the engine, so a note in the text is noise pretending
        // to be transparency.
        try {
            long startedAt = System.currentTimeMillis(); // feeds the router's speed ranking
            String reply = withFlakeRetry(() ->
                    prepare(resolved, voice, user, conversationRef, message, files).call().content());
            // Small models sometimes LEAK a malformed tool call as plain text
            // ("function=searchWeb>{...}") instead of calling it — the API
            // can't catch that, so we do: escalate the turn to the full engine
            // and the user never sees the junk.
            if (resolved.liteTools() && leakedToolCall(reply)) {
                log.warn("Quick lane leaked a malformed tool call — escalating to the full engine");
                var heavy = access.resolve(user.id(), null);
                chargeAllowance(user, heavy, charged);
                String better = withFlakeRetry(() ->
                        prepare(heavy, voice, user, conversationRef, message, files).call().content());
                health.recordSuccess(heavy.healthScope());
                return new AgentReply(better, brainLabel(heavy));
            }
            // An engine can finish "successfully" and say NOTHING. Gemini does
            // it reliably after generating an image: the picture is made, the
            // model returns empty text, and the user is handed a blank bubble
            // with no clue anything happened. Treat silence as a failure and
            // let another engine answer.
            if (isBlank(reply)) {
                log.warn("Engine '{}' returned an empty reply — trying another engine", resolved.id());
                var second = access.failoverFor(user.id(), resolved.id(), hasImages(files));
                if (second.isPresent()) {
                    var other = second.get();
                    chargeAllowance(user, other, charged);
                    String retry = withFlakeRetry(() ->
                            prepare(other, voice, user, conversationRef, message, files).call().content());
                    if (!isBlank(retry)) {
                        health.recordSuccess(other.healthScope());
                        return new AgentReply(retry, brainLabel(other));
                    }
                }
                return new AgentReply("I couldn't put that into words just now — please send it again.",
                        brainLabel(resolved));
            }
            health.recordSuccess(resolved.healthScope(), System.currentTimeMillis() - startedAt);
            return new AgentReply(reply, brainLabel(resolved));
        } catch (RuntimeException e) {
            // Record the failure either way; then, if this is the kind of
            // outage another engine can cover (quota/down/retired model),
            // answer with the next best engine instead of erroring.
            ProviderException recorded = health.failure(resolved.healthScope(), resolved.label(), e);
            // Up to MAX_FAILOVERS other engines, healthiest first. One hop was
            // not enough: a dead own key followed by a misbehaving Gemini left
            // the person with an error while Groq sat idle and healthy.
            var tried = new java.util.HashSet<String>(java.util.Set.of(resolved.id()));
            String failedId = resolved.id();
            for (int hop = 0; hop < MAX_FAILOVERS && failoverWorthy(recorded.category()); hop++) {
                var next = access.failoverFor(user.id(), tried, hasImages(files));
                if (next.isEmpty()) {
                    break;
                }
                var fallback = next.get();
                tried.add(fallback.id());
                log.warn("Engine '{}' failed ({}) — failing over to '{}'",
                        failedId, recorded.category(), fallback.id());
                // The fallback may be a SERVER key even though the first choice was
                // the user's own. Without this, anyone whose own key ran dry became
                // an uncapped consumer of the shared pool.
                charged = chargeAllowance(user, fallback, charged);
                try {
                    String reply = withFlakeRetry(() ->
                            prepare(fallback, voice, user, conversationRef, message, files).call().content());
                    health.recordSuccess(fallback.healthScope());
                    return new AgentReply(reply, brainLabel(fallback));
                } catch (RuntimeException e2) {
                    recorded = health.failure(fallback.healthScope(), fallback.label(), e2);
                    failedId = fallback.id();
                }
            }
            throw recorded;
        }
    }

    /** How many other engines one message may fall back to after the first fails. */
    private static final int MAX_FAILOVERS = 2;

    /** What a streamed turn needs in order to hand itself to another engine. */
    private record StreamTurn(AuthenticatedUser user, String conversationRef, String message,
                              List<StoredFile> files, boolean voice, AtomicBoolean emitted,
                              java.util.concurrent.atomic.AtomicReference<String> answering,
                              java.util.Set<String> tried) {
    }

    /**
     * Streaming failover. Only before ANY token has reached the person (so they
     * never see half an answer from two engines), and only for outages another
     * engine can cover: the healthiest engine not yet tried takes the turn, up
     * to MAX_FAILOVERS times, and the brain tag follows it.
     */
    private Flux<String> streamFailover(Throwable e, StreamTurn turn, String failedId, boolean charged,
                                        int hopsLeft) {
        if (hopsLeft <= 0 || turn.emitted().get() || !(e instanceof ProviderException recorded)
                || !failoverWorthy(recorded.category())) {
            return Flux.error(e);
        }
        var next = access.failoverFor(turn.user().id(), turn.tried(), hasImages(turn.files()));
        if (next.isEmpty()) {
            return Flux.error(e);
        }
        var fallback = next.get();
        turn.tried().add(fallback.id());
        log.warn("Engine '{}' failed ({}) — failing over to '{}' (stream)",
                failedId, recorded.category(), fallback.id());
        boolean paid;
        try {
            // same shared-pool charge as the non-streaming path; if they are
            // out for today this surfaces as the limit message, not a crash
            paid = chargeAllowance(turn.user(), fallback, charged);
        } catch (org.springframework.web.server.ResponseStatusException walled) {
            return Flux.error(walled);
        }
        final boolean chargedNow = paid;
        Flux<String> stream;
        try {
            stream = prepare(fallback, turn.voice(), turn.user(), turn.conversationRef(), turn.message(),
                    turn.files()).stream().content();
        } catch (RuntimeException e2) {
            return streamFailover(health.failure(fallback.healthScope(), fallback.label(), e2),
                    turn, fallback.id(), chargedNow, hopsLeft - 1);
        }
        turn.answering().set(brainLabel(fallback));
        return stream
                .doOnNext(t -> turn.emitted().set(true))
                .doOnComplete(() -> health.recordSuccess(fallback.healthScope()))
                .onErrorMap(e2 -> health.failure(fallback.healthScope(), fallback.label(), e2))
                .onErrorResume(e2 -> streamFailover(e2, turn, fallback.id(), chargedNow, hopsLeft - 1));
    }

    /** "auto" → the smart router picks the lane; anything else resolves as before. */
    /**
     * Spends one of the user's daily shared-pool messages, or refuses with a way
     * forward. Free lanes and users on their own key never reach the counter.
     *
     * Called again whenever a turn switches engines, because a switch can land
     * on a SERVER key after starting on the user's own — the hole that let
     * anyone with an exhausted key drain the shared pool without limit.
     *
     * @param alreadyCharged this turn has already spent a message; one user
     *                       message costs at most one, and nobody gets walled
     *                       half-way through a turn they already paid for
     * @return whether a message has now been charged for this turn
     */
    private boolean chargeAllowance(AuthenticatedUser user, ProviderAccessService.ResolvedProvider resolved,
                                    boolean alreadyCharged) {
        if (alreadyCharged) {
            return true;
        }
        if (!usage.enabled() || !resolved.drawsOnServerPool() || usage.exempt(user.email())) {
            return false;
        }
        if (!usage.hasRemaining(user.id())) {
            boolean hasOwnKey = access.optionsFor(user.id()).stream()
                    .anyMatch(ProviderAccessService.AccessOption::ownKey);
            log.info("User {} hit the daily shared-pool allowance ({}), ownKey={}",
                    user.id(), usage.cap(), hasOwnKey);
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.TOO_MANY_REQUESTS, usage.wallMessage(hasOwnKey));
        }
        usage.record(user.id());
        return true;
    }

    private ProviderAccessService.ResolvedProvider resolveLane(Long userId, String provider,
                                                               String message, List<StoredFile> files) {
        if (ProviderAccessService.AUTO_ID.equalsIgnoreCase(provider == null ? "" : provider.trim())) {
            var lane = access.resolveAuto(userId, message, !files.isEmpty());
            log.info("Auto router picked '{}' lane", lane.id());
            return lane;
        }
        return access.resolve(userId, provider);
    }

    /** What the UI shows as "who answered": engine + the concrete model. */
    private static String brainLabel(ProviderAccessService.ResolvedProvider resolved) {
        return resolved.model() == null || resolved.model().isBlank()
                ? resolved.label()
                : resolved.label() + " · " + resolved.model();
    }

    /** No answer at all — null, empty, or nothing but whitespace. */
    private static boolean isBlank(String reply) {
        return reply == null || reply.isBlank();
    }

    /** A small model's tool call that leaked into the text instead of being executed. */
    private static boolean leakedToolCall(String reply) {
        if (reply == null || reply.strip().isEmpty()) {
            return true; // nothing usable came back — let a real engine answer
        }
        // Degenerate fragments like "{}" or "[]": junk with no actual words.
        if (!reply.matches("(?s).*\\p{L}.*")) {
            return true;
        }
        return reply.contains("<function=") || reply.contains("</function>")
                || reply.contains("<tool_call") || reply.contains("<|tool")
                || reply.matches("(?s).*\\bfunction=\\w+>?\\s*\\{.*");
    }

    /** Outages another engine can cover. A bad key or a model flake is handled elsewhere. */
    private static boolean failoverWorthy(AiErrorCategory category) {
        return category == AiErrorCategory.QUOTA
                || category == AiErrorCategory.PROVIDER_DOWN
                || category == AiErrorCategory.MODEL_UNAVAILABLE;
    }

    private static boolean hasImages(List<StoredFile> files) {
        return files.stream().anyMatch(f -> "image".equals(f.getKind()));
    }

    /**
     * Free Llama models occasionally emit a tool call in broken syntax and the
     * provider 400s the whole turn (Groq: "tool_use_failed"). The request was
     * fine — a single invisible retry almost always succeeds.
     */
    private static String withFlakeRetry(Supplier<String> call) {
        try {
            return call.get();
        } catch (RuntimeException e) {
            if (AiErrorClassifier.classify(e) != AiErrorCategory.TOOL_CALL_FLAKE) {
                throw e;
            }
            log.info("Model fumbled a tool call — retrying the turn once");
            return call.get();
        }
    }

    /** Streaming variant: emits the reply token by token. Every outcome is health-tracked. */
    public StreamReply chatStream(AuthenticatedUser user, String conversationRef, String message, String provider,
                                  boolean voice,
                                  List<Long> attachmentIds) {
        List<StoredFile> files = attachmentService.fetchAll(user.id(), attachmentIds);
        var chosen = resolveLane(user.id(), provider, message, files);
        // Quick lane runs BUFFERED, not streamed: a small model's leaked
        // tool-call junk must be caught (and escalated) before the user sees
        // a single token. Quick replies are short — nothing is lost.
        if (chosen.liteTools()) {
            AgentReply result = chat(user, conversationRef, message, provider, voice, attachmentIds);
            return new StreamReply(result::brain, Flux.just(result.reply()));
        }
        var resolved = routeForImages(user.id(), chosen, files);
        boolean charged = chargeAllowance(user, resolved, false);
        // (no vision preamble — the brain tag names the engine that answered;
        // a failover below swaps it before the first token goes out)
        var answering = new java.util.concurrent.atomic.AtomicReference<>(brainLabel(resolved));
        long streamStartedAt = System.currentTimeMillis();
        Flux<String> stream;
        try {
            stream = prepare(resolved, voice, user, conversationRef, message, files).stream().content();
        } catch (RuntimeException e) {
            throw health.failure(resolved.healthScope(), resolved.label(), e);
        }
        // Same invisible retry as chat(): a fumbled tool call usually dies
        // before any token is emitted, so resubscribing is safe — and we only
        // retry when NOTHING has reached the user yet (no duplicated text).
        AtomicBoolean emitted = new AtomicBoolean(false);
        Flux<String> primary = stream
                .doOnNext(t -> emitted.set(true))
                .retryWhen(Retry.max(1)
                        .filter(e -> !emitted.get()
                                && AiErrorClassifier.classify(e) == AiErrorCategory.TOOL_CALL_FLAKE)
                        .doBeforeRetry(s -> log.info("Model fumbled a tool call — retrying the stream once")))
                .doOnComplete(() -> health.recordSuccess(resolved.healthScope(),
                        System.currentTimeMillis() - streamStartedAt))
                // records the failure AND wraps it as a classified ProviderException
                .onErrorMap(e -> health.failure(resolved.healthScope(), resolved.label(), e));

        // Failover: if the engine died before ANY token reached the user and
        // the outage is coverable (quota/down/retired model), answer with the
        // next best engine instead — the brain tag then names that engine.
        var turn = new StreamTurn(user, conversationRef, message, files, voice, emitted, answering,
                new java.util.HashSet<>(java.util.Set.of(resolved.id())));
        Flux<String> withFailover = primary.onErrorResume(e ->
                streamFailover(e, turn, resolved.id(), charged, MAX_FAILOVERS));
        // Same silence problem as the non-streaming path: a stream can complete
        // without ever emitting a token, leaving an empty bubble on screen.
        // Say something rather than nothing.
        Flux<String> finalStream = withFailover
                .switchIfEmpty(Flux.just("I couldn't put that into words just now — please send it again."));
        return new StreamReply(answering::get, finalStream);
    }

    /**
     * Text-only engines must never receive image input. When the message has
     * images and the chosen engine can't see, swap in a vision-capable engine
     * for this one turn (the user's own key wins, per BYOK).
     */
    private ProviderAccessService.ResolvedProvider routeForImages(Long userId,
                                                                  ProviderAccessService.ResolvedProvider chosen,
                                                                  List<StoredFile> files) {
        boolean hasImages = files.stream().anyMatch(f -> "image".equals(f.getKind()));
        if (!hasImages) {
            return chosen;
        }
        return access.visionFallback(userId, chosen).orElse(chosen);
    }

    public String runScheduledTask(AuthenticatedUser user, ScheduledTask task) {
        var resolved = access.resolveForTask(user.id(), task.getProvider());
        // Counted, never refused: this spends the shared pool so it belongs in
        // the tally, but the user committed to this work earlier and a post that
        // silently never happens is worse than a slightly overdrawn allowance.
        if (usage.enabled() && resolved.drawsOnServerPool() && !usage.exempt(user.email())) {
            usage.record(user.id());
        }
        String message = "Automated run of scheduled task #%d. Execute this instruction now: %s"
                .formatted(task.getId(), task.getInstruction());
        try {
            String result = withFlakeRetry(() -> request(resolved, user,
                    "u" + user.id() + ":task-" + task.getId(), message, true, false, List.of()).call().content());
            health.recordSuccess(resolved.healthScope());
            return result;
        } catch (RuntimeException e) {
            // the friendly classified message becomes the task's stored result
            throw health.failure(resolved.healthScope(), resolved.label(), e);
        }
    }

    private ChatClient.ChatClientRequestSpec prepare(ProviderAccessService.ResolvedProvider resolved,
                                                     boolean voice,
                                                     AuthenticatedUser user, String conversationRef, String message,
                                                     List<StoredFile> files) {
        String memoryKey = conversationService.resolveMemoryKey(user.id(), conversationRef, message);
        return request(resolved, user, memoryKey, message, false, voice, files);
    }

    private ChatClient.ChatClientRequestSpec request(ProviderAccessService.ResolvedProvider resolved,
                                                     AuthenticatedUser user,
                                                     String memoryKey, String userMessage, boolean automatedRun,
                                                     boolean voice,
                                                     List<StoredFile> files) {
        // Attached images go to the model as real image input (Spring AI Media),
        // never as a "file path" the model would have to pretend to open.
        List<Media> images = files.stream()
                .filter(f -> "image".equals(f.getKind()))
                .map(f -> new Media(MimeTypeUtils.parseMimeType(f.getMime()),
                        new ByteArrayResource(f.getContent())))
                .toList();
        String text = messageText(userMessage, files);

        var spec = resolved.client().prompt()
                .system(Prompts.system(user, connectionService.promptSummary(user.id()),
                        notesSummary(user.id()), automatedRun, resolved.toolCapable(), resolved.liteTools(), voice))
                .user(u -> {
                    u.text(text);
                    if (!images.isEmpty()) {
                        u.media(images.toArray(Media[]::new));
                    }
                })
                .advisors(a -> a.param(ChatMemory.CONVERSATION_ID, memoryKey));

        // Chat-only engines (e.g. OpenRouter's free models) reject tool
        // definitions outright — so they get none, and the prompt tells the
        // model to be upfront about it.
        if (!resolved.toolCapable()) {
            return spec;
        }

        // The router's chit-chat lanes get NO tools at all: small models emit
        // malformed tool junk even unprompted ("hi" → "{}"), and every message
        // that could need a tool (questions, facts, actions) routes to the
        // full engines anyway.
        if (resolved.liteTools()) {
            return spec;
        }

        List<Object> tools = new ArrayList<>();
        // The scheduler remembers which brain the user was talking to, so the
        // task later runs on that same provider.
        tools.add(new SchedulerTools(taskRepository, user.id(), resolved.id()));
        tools.add(new MemoryTools(noteRepository, user.id()));
        tools.add(webTools);
        // Always available: falls back to a keyless free image engine.
        tools.add(new ImageTools(imageGenerationService, attachmentService, activityService, user.id()));
        tools.add(new MessagingTools(telegramService, webhookService,
                connectionService.telegramConfig(user.id()),
                connectionService.webhookUrl(user.id(), Connection.Type.DISCORD),
                connectionService.webhookUrl(user.id(), Connection.Type.SLACK),
                activityService, user.id()));
        // Exactly ONE email tool per user: direct SMTP wins (private path);
        // Composio-connected Gmail is the fallback. Same tool name either way.
        connectionService.emailSettings(user.id()).ifPresentOrElse(
                settings -> tools.add(new EmailTools(emailService, settings, activityService, user.id())),
                () -> connectionService.composioGmailAccount(user.id())
                        .ifPresent(account -> tools.add(new ComposioEmailTools(
                                composioService, account, activityService, user.id()))));
        connectionService.linkedInAccount(user.id())
                .ifPresent(account -> tools.add(new LinkedInTools(linkedInService, account, activityService,
                        attachmentService, user.id())));
        connectionService.gitHubAccount(user.id())
                .ifPresent(account -> tools.add(new GitHubTools(gitHubService, account.accessToken(), activityService, user.id())));
        connectionService.googleCalendarAccount(user.id())
                .ifPresent(account -> tools.add(new GoogleCalendarTools(googleCalendarService, connectionService,
                        activityService, user.id(), account)));
        spec = spec.tools(tools.toArray());

        // MCP apps (com.sahayak.mcp): extra tools imported live from official
        // servers. Triple-gated — message must be about the app, the user must
        // have it connected, and only the catalog's allowlist gets through — so
        // a message that isn't about them pays zero tokens for them.
        var mcpTools = mcpToolService.toolsFor(user.id(), userMessage);
        if (!mcpTools.isEmpty()) {
            spec = spec.toolCallbacks(mcpTools);
        }
        return spec;
    }

    /** Combined cap across ALL documents in one message (~12k tokens). */
    private static final int MAX_DOC_CHARS_TOTAL = 48_000;

    /**
     * The text actually sent to the model: fills in a default for
     * attachment-only sends, and inlines the extracted text of attached
     * documents (extracted server-side by Tika — the model never "opens"
     * files). Oversized content is truncated with an honest marker.
     */
    private String messageText(String userMessage, List<StoredFile> files) {
        StringBuilder text = new StringBuilder(
                (userMessage == null || userMessage.isBlank())
                        ? "Please look at the attached file(s) and respond to them."
                        : userMessage);
        // Attached images also get their storage ids listed, so the model can
        // pass them to postImageToLinkedIn — or embed them in a scheduleTask
        // instruction (storage outlives the chat, so a post firing days later
        // still finds its image).
        String imageIds = files.stream()
                .filter(f -> "image".equals(f.getKind()))
                .map(f -> "attachment id #" + f.getId() + " (" + f.getFilename() + ")")
                .collect(Collectors.joining(", "));
        if (!imageIds.isEmpty()) {
            text.append("\n\n[Attached image(s), also sent to you visually: ").append(imageIds).append(".]");
        }
        int budget = MAX_DOC_CHARS_TOTAL;
        for (StoredFile file : files) {
            if (!"doc".equals(file.getKind())) {
                continue;
            }
            String extracted = budget > 0 ? documentTextService.extract(file) : null;
            if (budget <= 0) {
                text.append("\n\n[Document \"").append(file.getFilename())
                        .append("\" was attached too, but the combined size limit was reached — ")
                        .append("tell the user to send it in a separate message.]");
            } else if (extracted == null) {
                text.append("\n\n[Document \"").append(file.getFilename())
                        .append("\" was attached but its text could not be extracted ")
                        .append("(it may be scanned, corrupt or password-protected). Be upfront about that.]");
            } else {
                if (extracted.length() > budget) {
                    extracted = extracted.substring(0, budget)
                            + "\n[… truncated: combined document size limit reached]";
                }
                budget -= extracted.length();
                // "already extracted / don't fetch" is load-bearing: without it,
                // smaller models see a filename and try to "open" it with a
                // web tool (observed with llama on Groq), which hard-fails.
                text.append("\n\n--- Attached document \"").append(file.getFilename())
                        .append("\" — its full text is ALREADY extracted below. ")
                        .append("Do NOT call any tool to open, fetch or read this file; just use this text. ---\n")
                        .append(extracted)
                        .append("\n--- End of \"").append(file.getFilename()).append("\" ---");
            }
        }
        return text.toString();
    }

    private String notesSummary(Long userId) {
        List<AgentNote> recent = noteRepository.findTop15ByUserIdOrderByCreatedAtDesc(userId);
        if (recent.isEmpty()) {
            return "(none yet)";
        }
        String summary = recent.stream()
                .map(note -> "- " + note.getContent())
                .collect(Collectors.joining("\n"));
        long total = noteRepository.countByUserId(userId);
        if (total > recent.size()) {
            summary += "\n(" + (total - recent.size()) + " older notes exist — call listNotes to see all)";
        }
        return summary;
    }
}
