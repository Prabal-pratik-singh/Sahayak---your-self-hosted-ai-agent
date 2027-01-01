package com.sahayak.agent;

import com.sahayak.keys.UserAiKeyService;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Decides, per user, which AI engines exist and WHOSE key each request uses:
 * the user's own key wins; the server's key is the fallback. Health is
 * tracked per key scope, so one user's exhausted quota never shows up as a
 * problem for anyone else.
 */
@Service
public class ProviderAccessService {

    /** One engine available to this user. */
    public record AccessOption(String id, String label, String model, boolean ownKey, boolean toolCapable,
                               boolean visionCapable) {
    }

    /**
     * A fully resolved choice, ready to run a chat turn.
     *
     * @param model     the concrete model name, shown to the user as "who answered"
     * @param liteTools true for the router's quick lane: a small model that
     *                  gets ONLY the web toolbelt (small models fumble large
     *                  tool sets) and a trimmed system prompt.
     */
    public record ResolvedProvider(String id, String label, String model, ChatClient client, String healthScope,
                                   boolean toolCapable, boolean visionCapable, boolean liteTools) {

        /**
         * Whether answering this way spends the server's shared free tiers — the
         * only thing a daily allowance should ever count.
         *
         * The local brain costs nothing, and a user on their own key is spending
         * their own quota; both are free to the pool. Own keys are recognisable
         * because {@link #resolve} scopes their health per user ("gemini:u4").
         */
        public boolean drawsOnServerPool() {
            return !LOCAL_ID.equals(id) && healthScope != null && !healthScope.contains(":u");
        }
    }

    /** Pseudo-provider id the client sends to ask for smart routing. */
    public static final String AUTO_ID = "auto";
    /** The free local-brain lane — never billed to anyone, never metered. */
    public static final String LOCAL_ID = "local";

    // Safety veto, checked before anything else: a message touching actions,
    // code, feelings or facts must NEVER ride a small lane — even one that
    // also looks like chit-chat ("how are you holding up since the funeral").
    // This list no longer does the routing (see CHIT_CHAT below); it only
    // guards that floor.
    private static final java.util.regex.Pattern NEEDS_MUSCLE = java.util.regex.Pattern.compile(
            "\\b(post|schedule|remind|reminder|email|mail|send|calendar|event|meeting|invite"
                    + "|issue|repo|github|commit|commits|branch|linkedin|telegram|slack|discord|gmail"
                    + "|generate|image|picture|photo|poster|logo"
                    + "|note|remember|forget|task|cancel|upload|publish|tweet|draft"
                    + "|code|coding|bug|debug|error|function|script|program|java|python|javascript|sql|api"
                    + "|explain|analy[sz]e|solve|prove|calculate|essay|write|plan|summari[sz]e|compare|review"
                    // Feelings and big questions were slipping through to the 3B
                    // local brain — which is built for "hi" and answers them in
                    // two flat sentences. They need the full engine, and anything
                    // that sounds like real distress must never get the small one.
                    // NOTE: the whole alternation is wrapped in \b(...)\b, so a bare
                    // stem like "philosoph" would NOT match "philosophy" — word
                    // stems need an explicit \w* to cover their endings.
                    + "|feel\\w*|sad|lonely|alone|depress\\w*|anxi\\w*|stress\\w*|upset"
                    + "|cry\\w*|hurt\\w*|heartbroken|breakup|grie\\w*|died|death|dying|suicid\\w*"
                    + "|worthless|hopeless|give up|scared|afraid|worried|guilt\\w*|shame|regret\\w*"
                    + "|meaning\\w*|purpose|philosoph\\w*|existen\\w*|conscious\\w*|soul|god|religio\\w*"
                    + "|moral\\w*|ethic\\w*|advice|confus\\w*|stuck|motivat\\w*|inspir\\w*|dream\\w*"
                    + "|ambition|failure|life|love|relationship\\w*|friendship|family|career"
                    + "|future|belief|believe"
                    // current-facts questions: the big model reliably uses searchWeb, the small one shrugs
                    + "|latest|current|today|tonight|tomorrow|yesterday|news|price|cost|score|match|won|winner"
                    + "|version|release|weather|stock|rate|when is|who is|where is)\\b",
            java.util.regex.Pattern.CASE_INSENSITIVE);
    private static final int SIMPLE_MAX_CHARS = 220;

    // The small lanes take ONLY what this allowlist positively recognises as
    // chit-chat: greetings, thanks, acknowledgements, goodbyes and social
    // questions — alone or strung together ("ok thanks bye!"), padded with
    // any punctuation and emoji. Everything unrecognised goes to the FULL
    // engine.
    //
    // It used to be the other way round: everything stayed small unless the
    // NEEDS_MUSCLE denylist caught it, and real topics kept slipping through —
    // "spring boot roadmap", the typo'd "tel me abut spring boot", Hinglish
    // "spring boot ke bare me batao" all landed on the 3B brain and got two
    // vague lines back. No denylist can enumerate every topic in every
    // spelling; an allowlist CAN enumerate hello and thanks. The worst
    // misroute is now a greeting costing one big-engine call — never a real
    // question getting a toy answer.
    private static final String CHIT_CHAT_WORDS =
            // social questions — the one kind of question the small lane is
            // actually good at, so they stay free
            "how are you doing|how are you|how r u|how are u|how is it going|how's it going"
                    + "|hows it going|how do you do|how was your|what's up|whats up|wassup|sup"
                    + "|kaise ho|kaise hain|kya haal|kya chal raha|sab thik|sab theek"
                    // greetings
                    + "|good (morning|afternoon|evening|night|day)|hi+|hey+|heya|hello+|helo"
                    + "|yo+|namaste|namaskar|salaam|hola|gm|gn|morning|evening"
                    // thanks & you're-welcome
                    + "|thank you|thank u|thanks+|thanku|thankyou|thnx|thx|tysm|ty"
                    + "|dhanyawad|dhanyavad|shukriya|welcome"
                    // goodbyes
                    + "|bye+|goodbye|good bye|tata|cya|see you|see ya|take care|alvida"
                    // acknowledgements & reactions
                    + "|ok+|okay+|ohk|k+|fine|cool+|nice+|great+|awesome|perfect|good|sure|done"
                    + "|yes+|yep+|yeah+|ya|haan+|han|ha+|no+|nope|nah+|hm+|oh+|wow+|oho+"
                    + "|acha+|accha+|achha+|thik|theek|hai|sahi|right|got it"
                    // laughter
                    + "|lol+|lmao+|rofl|haha+|hehe+|hihi+"
                    // harmless tag-alongs ("thanks a lot bro", "hello there")
                    + "|you|u|ur|there|bro+|bhai+|bhaiya|yaar+|dost|buddy|dude|man|sir|madam|ji"
                    + "|dear|friend|sahayak|guys|everyone|all|again|so|much|very|a|lot"
                    + "|pls|please|too|day|week|weekend";
    // Whitespace, punctuation, symbols/emoji, combining marks, format chars
    // (ZWJ etc.) — allowed around and between the words, never instead of them.
    private static final String CHIT_CHAT_FLUFF = "[\\s\\p{P}\\p{S}\\p{M}\\p{Cf}]";
    private static final java.util.regex.Pattern CHIT_CHAT = java.util.regex.Pattern.compile(
            CHIT_CHAT_FLUFF + "*(?:" + CHIT_CHAT_WORDS + ")"
                    + "(?:" + CHIT_CHAT_FLUFF + "+(?:" + CHIT_CHAT_WORDS + ")){0,5}"
                    + CHIT_CHAT_FLUFF + "*",
            java.util.regex.Pattern.CASE_INSENSITIVE);

    private final AiModelRegistry registry;
    private final ChatClientFactory factory;
    private final UserAiKeyService userKeys;
    private final OllamaService ollama;
    private final com.sahayak.monitoring.ProviderHealthService health;
    private final String serverGroqKey;
    private final String lightModel;
    private volatile ChatClient lightClient; // lazy; benign if two threads race to build it

    public ProviderAccessService(AiModelRegistry registry, ChatClientFactory factory, UserAiKeyService userKeys,
                                 OllamaService ollama,
                                 com.sahayak.monitoring.ProviderHealthService health,
                                 @org.springframework.beans.factory.annotation.Value("${app.groq.api-key:}")
                                 String serverGroqKey,
                                 @org.springframework.beans.factory.annotation.Value("${app.groq.light-model:openai/gpt-oss-20b}")
                                 String lightModel) {
        this.registry = registry;
        this.factory = factory;
        this.userKeys = userKeys;
        this.ollama = ollama;
        this.health = health;
        this.serverGroqKey = serverGroqKey;
        this.lightModel = lightModel;
    }

    /**
     * Smart routing ("Auto" in the brain dropdown), cheapest capable lane first:
     * 1. LOCAL — Sahayak's own brain via Ollama: zero cost, no quota. Optional;
     *    folds away when the container isn't running or the model isn't pulled.
     * 2. QUICK — small fast model on Groq (its own free-quota bucket); skipped
     *    for users with their own key, since it runs on the server's key.
     * 3. the full default engine for everything else.
     * Escalation on failure rides the existing failover (lane ids "local" and
     * "quick" never appear in optionsFor, so failoverFor picks a full engine).
     *
     * The heavy lane picks the best engine available right now rather than
     * always the same one — see {@link #bestHeavy}.
     */
    public ResolvedProvider resolveAuto(Long userId, String message, boolean hasAttachments) {
        if (!hasAttachments && isSimple(message)) {
            if (ollama.available()) {
                return new ResolvedProvider(LOCAL_ID, "Local", ollama.model(), ollama.client(), LOCAL_ID,
                        true, false, true);
            }
            // The quick lane runs on the SERVER's Groq key, so it counts against
            // the shared allowance. Someone with their own key never pays that:
            // their small talk goes to their own engine (bestHeavy ranks it first).
            boolean ownKey = optionsFor(userId).stream().anyMatch(o -> o.ownKey() && o.toolCapable());
            if (!ownKey && !serverGroqKey.isBlank()) {
                if (lightClient == null) {
                    lightClient = factory.createWithModel("groq", serverGroqKey, lightModel);
                }
                return new ResolvedProvider("quick", "Quick", lightModel, lightClient, "groq:light",
                        true, false, true);
            }
        }
        return bestHeavy(userId);
    }

    /** An engine that hasn't answered yet — ranked mid-pack so it still gets tried. */
    private static final long UNMEASURED_MS = 2500;

    /**
     * Auto's heavy lane: the best engine available <em>right now</em>.
     *
     * It used to be whichever engine was configured as the default, every time.
     * With one engine that was fine; with six it meant a rate-limited Groq was
     * still asked first — the user paid for a doomed call AND the failover
     * behind it, which is most of the delay people feel. Ranking, in order:
     *
     * <ol>
     *   <li><b>Healthy over unhealthy</b> — an engine that just returned "rate
     *       limited" or "out of credit" is skipped instead of being asked again,
     *       so the slow path is avoided rather than recovered from. This comes
     *       before the user's own key: a dead own key used to be asked first on
     *       every message.</li>
     *   <li><b>The user's own key</b> — their quota, no shared cost, no daily cap.</li>
     *   <li><b>Measured speed</b> — the fastest engine on real replies wins;
     *       untried engines sit mid-pack so they still get sampled.</li>
     * </ol>
     *
     * Load-spreading falls out of this for free: whichever engine hits its limit
     * drops out of first place until it recovers, so traffic moves across the
     * pool instead of draining one key.
     */
    private ResolvedProvider bestHeavy(Long userId) {
        List<AccessOption> usable = optionsFor(userId).stream()
                .filter(AccessOption::toolCapable)
                .toList();
        if (usable.isEmpty()) {
            return resolve(userId, null); // nothing tool-capable — keep old behaviour
        }
        AccessOption best = usable.stream()
                .min(healthiestFirst(userId)
                        .thenComparingLong(o -> health.avgMillis(scopeOf(o, userId), UNMEASURED_MS)))
                .orElseThrow();
        return resolve(userId, best.id());
    }

    /**
     * Healthy engines first, then the user's own keys. Health comes first
     * because an own key that is out of credit (Mistral answers 402) would
     * otherwise be asked first on every single message, failing each time
     * before another engine got a turn. Such a key drops back for ten minutes
     * and is then tried again. A single slow reply does not count: see
     * {@link com.sahayak.monitoring.ProviderHealthService#ownKeyWorthAsking}.
     */
    private java.util.Comparator<AccessOption> healthiestFirst(Long userId) {
        return java.util.Comparator
                .comparing((AccessOption o) -> o.ownKey()
                        ? !health.ownKeyWorthAsking(scopeOf(o, userId))
                        : !health.usable(scopeOf(o, userId)))
                .thenComparing(o -> !o.ownKey());
    }

    /** The person's own engine, healthiest first. Empty when they have not added a key that fits. */
    public Optional<ResolvedProvider> ownEngine(Long userId, boolean needVision) {
        return optionsFor(userId).stream()
                .filter(o -> o.ownKey() && o.toolCapable())
                .filter(o -> !needVision || o.visionCapable())
                .min(healthiestFirst(userId))
                .map(o -> resolve(userId, o.id()));
    }

    /** Health is tracked per KEY: the server's own scope, or "id:uN" for a user's. */
    private static String scopeOf(AccessOption option, Long userId) {
        return option.ownKey() ? option.id() + ":u" + userId : option.id();
    }

    static boolean isSimple(String message) {
        if (message == null || message.isBlank()) {
            return false;
        }
        String text = message.strip();
        // Length first (regex cost), then the muscle veto — it outranks even
        // an allowlist hit, so nothing distress- or action-shaped ever
        // reaches a small model.
        if (text.length() > SIMPLE_MAX_CHARS || NEEDS_MUSCLE.matcher(text).find()) {
            return false;
        }
        // matches(), not find(): the WHOLE message must be chit-chat.
        // "hi, what is spring boot" contains a greeting but is not one.
        return CHIT_CHAT.matcher(text).matches();
    }

    public List<AccessOption> optionsFor(Long userId) {
        Set<String> mine = userKeys.providersOf(userId);
        List<AccessOption> options = new ArrayList<>();
        for (String id : ChatClientFactory.KNOWN_IDS) {
            boolean own = mine.contains(id);
            if (own || registry.has(id)) {
                options.add(new AccessOption(id, factory.labelOf(id), factory.modelOf(id), own,
                        factory.toolCapable(id), factory.visionCapable(id)));
            }
        }
        return options;
    }

    /** The engine used when the user doesn't pick one: server default, else their first key. */
    /**
     * The engine used when the user doesn't pick one.
     *
     * A user's OWN key wins over the server default. This used to be the other
     * way round, which was backwards for everyone: they'd burn the shared free
     * pool — and their own daily allowance — while the unlimited key they went
     * to the trouble of adding sat unused. Chat-only keys are skipped for the
     * default, because silently losing reminders and posting is worse than
     * spending a shared message; they stay pickable in the dropdown.
     */
    public String defaultFor(Long userId) {
        List<AccessOption> options = optionsFor(userId);
        var ownAndCapable = options.stream()
                .filter(o -> o.ownKey() && o.toolCapable())
                .map(AccessOption::id)
                .findFirst();
        if (ownAndCapable.isPresent()) {
            return ownAndCapable.get();
        }
        String serverDefault = registry.defaultId();
        if (serverDefault != null) {
            return serverDefault;
        }
        return options.stream().map(AccessOption::id).findFirst().orElse(null);
    }

    public ResolvedProvider resolve(Long userId, String requested) {
        String id = (requested == null || requested.isBlank())
                ? defaultFor(userId)
                : requested.trim().toLowerCase();
        if (id == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "No AI engine is available yet — add your own API key in Settings → AI engine keys.");
        }
        if (!factory.known(id)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown AI provider '" + requested + "'.");
        }
        Optional<ChatClient> own = userKeys.clientFor(userId, id);
        if (own.isPresent()) {
            return new ResolvedProvider(id, factory.labelOf(id), factory.modelOf(id), own.get(),
                    id + ":u" + userId, factory.toolCapable(id), factory.visionCapable(id), false);
        }
        ChatClient server = registry.clientOf(id);
        if (server != null) {
            return new ResolvedProvider(id, factory.labelOf(id), factory.modelOf(id), server, id,
                    factory.toolCapable(id), factory.visionCapable(id), false);
        }
        throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                factory.labelOf(id) + " is not available to you — this server has no key for it. "
                        + "Add your own key in Settings, or pick another engine.");
    }

    /**
     * For scheduled tasks: tasks exist to DO things, so a chat-only engine is
     * useless for them — prefer the stored engine, then any tool-capable one,
     * then whatever exists (the model will at least explain the limitation).
     */
    public ResolvedProvider resolveForTask(Long userId, String stored) {
        try {
            ResolvedProvider resolved = resolve(userId, stored);
            if (resolved.toolCapable()) {
                return resolved;
            }
        } catch (ResponseStatusException e) {
            /* stored engine gone — fall through */
        }
        return optionsFor(userId).stream()
                .filter(AccessOption::toolCapable)
                .findFirst()
                .map(o -> resolve(userId, o.id()))
                .orElseGet(() -> resolve(userId, null));
    }

    /**
     * When an engine is unavailable mid-conversation (quota exhausted,
     * provider down, model retired): the next best tool-capable engine to
     * answer with instead — the user's own keys first (BYOK), then server
     * engines. Empty when there is nothing to fall back to.
     */
    public Optional<ResolvedProvider> failoverFor(Long userId, String failedId, boolean needVision) {
        return failoverFor(userId, Set.of(failedId), needVision);
    }

    /** The best engine not yet tried this turn: healthy first, then own keys, stable order after. */
    public Optional<ResolvedProvider> failoverFor(Long userId, Set<String> alreadyTried, boolean needVision) {
        return optionsFor(userId).stream()
                .filter(AccessOption::toolCapable)
                .filter(o -> !needVision || o.visionCapable())
                .filter(o -> !alreadyTried.contains(o.id()))
                .sorted(healthiestFirst(userId))
                .findFirst()
                .map(o -> resolve(userId, o.id()));
    }

    /**
     * For messages that include an IMAGE: text-only engines must never receive
     * image input, so when the chosen engine can't see, auto-route this one
     * message to a vision-capable engine — preferring one the user brought
     * their own key for (BYOK), then any configured one. Empty when the chosen
     * engine already sees images; throws 400 when nobody here can.
     */
    public Optional<ResolvedProvider> visionFallback(Long userId, ResolvedProvider chosen) {
        if (chosen.visionCapable()) {
            return Optional.empty();
        }
        List<AccessOption> seeing = optionsFor(userId).stream()
                .filter(AccessOption::visionCapable)
                .toList();
        return seeing.stream().filter(AccessOption::ownKey).findFirst()
                .or(() -> seeing.stream().findFirst())
                .map(o -> resolve(userId, o.id()))
                .or(() -> {
                    throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                            chosen.label() + " can't see images, and no vision-capable engine is available. "
                                    + "Add a key for Gemini, Claude or ChatGPT in Settings → AI engine keys, "
                                    + "or send the message without the image.");
                });
    }
}
