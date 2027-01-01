package com.sahayak.agent;

import com.google.genai.Client;
import org.springframework.ai.anthropic.AnthropicChatModel;
import org.springframework.ai.anthropic.AnthropicChatOptions;
import org.springframework.ai.anthropic.api.AnthropicApi;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.MessageChatMemoryAdvisor;
import org.springframework.ai.chat.memory.ChatMemory;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatModel;
import org.springframework.ai.google.genai.GoogleGenAiChatOptions;
import org.springframework.ai.openai.OpenAiChatModel;
import org.springframework.ai.openai.OpenAiChatOptions;
import org.springframework.ai.openai.api.OpenAiApi;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Component;
import org.springframework.web.server.ResponseStatusException;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The ONE place that knows every supported AI engine: how to build a client
 * for it, and — crucially for honesty — whether it can use TOOLS ("actions":
 * scheduling, email, weather, …) or can only chat. Chat-only engines never
 * even receive tool definitions, because several free endpoints reject them.
 *
 * Most engines speak the OpenAI protocol, so they reuse the OpenAI client
 * pointed at a different address.
 */
@Component
public class ChatClientFactory {

    /**
     * Everything the app needs to know about one engine.
     *
     * @param toolCapable   can it take actions (scheduling, email, …)?
     * @param visionCapable can it SEE images? Text-only models (Groq/Cerebras
     *                      llama-3.3) must never receive image input.
     */
    public record ProviderSpec(String id, String label, boolean toolCapable, boolean visionCapable) {
    }

    private static final Map<String, ProviderSpec> SPECS = new LinkedHashMap<>() {{
        put("anthropic", new ProviderSpec("anthropic", "Claude", true, true));
        put("openai", new ProviderSpec("openai", "ChatGPT", true, true));
        put("gemini", new ProviderSpec("gemini", "Gemini", true, true));
        put("groq", new ProviderSpec("groq", "Groq", true, false));
        // (GitHub Models was an engine here until GitHub retired the whole
        // service on 2026-07-30 — a reminder that free tiers are mortal.)
        put("cerebras", new ProviderSpec("cerebras", "Cerebras", true, false));
        // Conservative: mistral-small + OpenRouter's free models are treated
        // as text-only rather than risking a hard provider error mid-chat.
        put("mistral", new ProviderSpec("mistral", "Mistral", true, false));
        // OpenRouter's FREE models mostly reject tool definitions, so it is
        // offered honestly as chat-only (its default model here is a free one).
        put("openrouter", new ProviderSpec("openrouter", "OpenRouter", false, false));
        // Cohere via its OpenAI-compatibility endpoint; tool calling verified
        // against the live API before being marked actions-capable.
        put("cohere", new ProviderSpec("cohere", "Cohere", true, false));
        // Hugging Face's router speaks the OpenAI shape and proxies many hosted
        // models; tool calling verified live before marking it actions-capable.
        put("huggingface", new ProviderSpec("huggingface", "Hugging Face", true, false));
        // DeepSeek is pay-as-you-go with no free tier — supported for anyone who
        // brings a funded key, but not pooled as a server engine here.
        put("deepseek", new ProviderSpec("deepseek", "DeepSeek", true, false));
    }};

    public static final List<String> KNOWN_IDS = List.copyOf(SPECS.keySet());

    private final MessageChatMemoryAdvisor memoryAdvisor;
    private final MessageChatMemoryAdvisor liteMemoryAdvisor;
    private final String anthropicModel;
    private final String openaiModel;
    private final String geminiModel;
    private final String groqModel;
    private final String cerebrasModel;
    private final String mistralModel;
    private final String openrouterModel;
    private final String cohereModel;
    private final String huggingfaceModel;
    private final String deepseekModel;

    public ChatClientFactory(ChatMemory chatMemory,
                             @Value("${spring.ai.anthropic.chat.options.model:claude-sonnet-5}") String anthropicModel,
                             @Value("${spring.ai.openai.chat.options.model:gpt-5-mini}") String openaiModel,
                             @Value("${spring.ai.google.genai.chat.options.model:gemini-2.5-flash}") String geminiModel,
                             @Value("${app.groq.model:openai/gpt-oss-120b}") String groqModel,
                             @Value("${app.cerebras.model:llama-3.3-70b}") String cerebrasModel,
                             @Value("${app.mistral.model:mistral-small-latest}") String mistralModel,
                             @Value("${app.cohere.model:command-a-03-2025}") String cohereModel,
                             @Value("${app.huggingface.model:meta-llama/Llama-3.3-70B-Instruct}") String huggingfaceModel,
                             @Value("${app.deepseek.model:deepseek-chat}") String deepseekModel,
                             @Value("${app.openrouter.model:nvidia/nemotron-3.5-lightning:free}") String openrouterModel) {
        this.memoryAdvisor = MessageChatMemoryAdvisor.builder(chatMemory).build();
        this.liteMemoryAdvisor = MessageChatMemoryAdvisor.builder(new LiteWindow(chatMemory)).build();
        this.anthropicModel = anthropicModel;
        this.openaiModel = openaiModel;
        this.geminiModel = geminiModel;
        this.groqModel = groqModel;
        this.cerebrasModel = cerebrasModel;
        this.mistralModel = mistralModel;
        this.openrouterModel = openrouterModel;
        this.cohereModel = cohereModel;
        this.huggingfaceModel = huggingfaceModel;
        this.deepseekModel = deepseekModel;
    }

    public boolean known(String providerId) {
        return providerId != null && SPECS.containsKey(providerId);
    }

    public String labelOf(String providerId) {
        ProviderSpec spec = SPECS.get(providerId);
        return spec != null ? spec.label() : providerId;
    }

    /** Can this engine take actions (tools), or only talk? */
    public boolean toolCapable(String providerId) {
        ProviderSpec spec = SPECS.get(providerId);
        return spec != null && spec.toolCapable();
    }

    /** Can this engine see images? Guard EVERY image send with this. */
    public boolean visionCapable(String providerId) {
        ProviderSpec spec = SPECS.get(providerId);
        return spec != null && spec.visionCapable();
    }

    public String modelOf(String providerId) {
        return switch (providerId) {
            case "anthropic" -> anthropicModel;
            case "openai" -> openaiModel;
            case "gemini" -> geminiModel;
            case "groq" -> groqModel;
            case "cerebras" -> cerebrasModel;
            case "mistral" -> mistralModel;
            case "openrouter" -> openrouterModel;
            case "cohere" -> cohereModel;
            case "huggingface" -> huggingfaceModel;
            case "deepseek" -> deepseekModel;
            default -> "?";
        };
    }

    /** Builds a chat client (with shared conversation memory) for this provider + key. */
    public ChatClient create(String providerId, String apiKey) {
        return ChatClient.builder(buildModel(providerId, apiKey)).defaultAdvisors(memoryAdvisor).build();
    }

    /** A bare client with NO memory — for key verification pings that must not touch chat history. */
    public ChatClient createBare(String providerId, String apiKey) {
        return ChatClient.builder(buildModel(providerId, apiKey)).build();
    }

    /**
     * A client on a SPECIFIC model instead of the provider's configured one —
     * used by the smart router's light lane (e.g. Groq's small instant model,
     * whose free-tier quota is a separate bucket from the big model's).
     * Shares the same conversation memory as everything else.
     */
    public ChatClient createWithModel(String providerId, String apiKey, String modelName) {
        ChatModel model = switch (providerId) {
            case "groq" -> openAiStyle(apiKey, "https://api.groq.com/openai", null, modelName);
            case "openai" -> openAiStyle(apiKey, null, null, modelName);
            default -> throw new IllegalArgumentException(
                    "createWithModel does not support provider '" + providerId + "' yet.");
        };
        return ChatClient.builder(model).defaultAdvisors(liteMemoryAdvisor).build();
    }

    /**
     * A client for ANY OpenAI-protocol endpoint by base URL — used for the
     * local Ollama brain (http://ollama:11434/v1), which needs no real key.
     * Writes to the same conversation memory as every other engine, but READS
     * through the lite window below.
     */
    public ChatClient createOpenAiCompatible(String baseUrl, String modelName) {
        return ChatClient.builder(openAiStyle("local-no-key", baseUrl, null, modelName))
                .defaultAdvisors(liteMemoryAdvisor)
                .build();
    }

    /**
     * Write-through, no-replay memory for the small chit-chat models
     * (local/quick lanes). 3B-class models have overwhelming recency bias:
     * ANY strong topic in replayed history hijacks them — "hi" after a web
     * search got answered with search-result ramblings, even with a trimmed
     * window. So the lite lanes answer each casual message fresh. Their
     * turns are still WRITTEN to the shared memory, so the full engines keep
     * complete conversation history — and anything that actually needs
     * context is question-shaped and routes to the full engines anyway.
     */
    private static final class LiteWindow implements ChatMemory {

        private final ChatMemory delegate;

        private LiteWindow(ChatMemory delegate) {
            this.delegate = delegate;
        }

        @Override
        public void add(String conversationId, java.util.List<org.springframework.ai.chat.messages.Message> messages) {
            delegate.add(conversationId, messages);
        }

        @Override
        public java.util.List<org.springframework.ai.chat.messages.Message> get(String conversationId) {
            return java.util.List.of();
        }

        @Override
        public void clear(String conversationId) {
            delegate.clear(conversationId);
        }
    }

    private ChatModel buildModel(String providerId, String apiKey) {
        return switch (providerId) {
            case "anthropic" -> AnthropicChatModel.builder()
                    .anthropicApi(AnthropicApi.builder().apiKey(apiKey).build())
                    .defaultOptions(AnthropicChatOptions.builder()
                            .model(anthropicModel).maxTokens(4096).build())
                    .build();
            case "gemini" -> GoogleGenAiChatModel.builder()
                    .genAiClient(Client.builder().apiKey(apiKey).build())
                    .defaultOptions(GoogleGenAiChatOptions.builder().model(geminiModel).build())
                    .build();
            case "openai" -> openAiStyle(apiKey, null, null, openaiModel);
            case "groq" -> openAiStyle(apiKey, "https://api.groq.com/openai", null, groqModel);
            case "cerebras" -> openAiStyle(apiKey, "https://api.cerebras.ai", null, cerebrasModel);
            case "mistral" -> openAiStyle(apiKey, "https://api.mistral.ai", null, mistralModel);
            case "openrouter" -> openAiStyle(apiKey, "https://openrouter.ai/api", null, openrouterModel);
            // non-standard base: Cohere serves the OpenAI shape under /compatibility/v1
            case "cohere" -> openAiStyle(apiKey, "https://api.cohere.ai/compatibility", null, cohereModel);
            case "huggingface" -> openAiStyle(apiKey, "https://router.huggingface.co", null, huggingfaceModel);
            case "deepseek" -> openAiStyle(apiKey, "https://api.deepseek.com", null, deepseekModel);
            default -> throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Unknown AI provider '" + providerId + "'.");
        };
    }

    private OpenAiChatModel openAiStyle(String apiKey, String baseUrl, String completionsPath, String modelName) {
        OpenAiApi.Builder api = OpenAiApi.builder().apiKey(apiKey);
        if (baseUrl != null) {
            api.baseUrl(baseUrl);
        }
        if (completionsPath != null) {
            api.completionsPath(completionsPath);
        }
        return OpenAiChatModel.builder()
                .openAiApi(api.build())
                .defaultOptions(OpenAiChatOptions.builder().model(modelName).build())
                .build();
    }
}
