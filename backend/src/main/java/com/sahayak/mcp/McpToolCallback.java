package com.sahayak.mcp;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

/**
 * The adapter plug between two tool shapes.
 *
 * Sahayak's AI engines already know Spring AI's tool shape (that is how
 * getWeather, scheduleTask, postToLinkedIn work). MCP tools have their own
 * shape. This class holds one imported MCP tool in the Spring AI shape:
 *
 *   - the DEFINITION the model reads: our prefixed name ("github_search_code"
 *     — prefixed so it can never collide with a hand-written tool), OUR short
 *     description from the catalog, and the trimmed input form;
 *   - the CALL: when the model uses it, hand the arguments to the executor,
 *     which speaks MCP to the real server.
 *
 * It is deliberately dumb — no networking, no caching, no retries in here.
 * The executor (McpToolService) owns all of that.
 */
class McpToolCallback implements ToolCallback {

    /** What actually runs the tool: (real tool name, arguments JSON) → answer text. */
    @FunctionalInterface
    interface Executor {
        String run(String toolName, String argumentsJson);
    }

    /** Only used to make answers JSON-safe; stateless, so one shared instance is fine. */
    private static final ObjectMapper JSON = new ObjectMapper();

    private final ToolDefinition definition;
    private final String realToolName; // the server's own name, without our prefix
    private final Executor executor;

    McpToolCallback(String prefixedName, String description, String trimmedSchemaJson,
                    String realToolName, Executor executor) {
        this.definition = ToolDefinition.builder()
                .name(prefixedName)
                .description(description)
                .inputSchema(trimmedSchemaJson)
                .build();
        this.realToolName = realToolName;
        this.executor = executor;
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    @Override
    public String call(String toolInput) {
        return asJson(executor.run(realToolName, toolInput));
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        return call(toolInput);
    }

    /**
     * Engines expect a tool's answer as JSON. That is what Spring AI's own
     * tools send (a plain String comes back wrapped in quotes), and Gemini
     * refuses raw text outright: "Failed to parse JSON: successfully
     * downloaded text file…" was the live failure. So:
     *   - real JSON (an object or a list) passes through untouched, keeping
     *     search results structured for the model;
     *   - anything else is wrapped as a JSON string.
     */
    static String asJson(String text) {
        String s = text == null ? "" : text.strip();
        boolean looksStructured = (s.startsWith("{") && s.endsWith("}"))
                || (s.startsWith("[") && s.endsWith("]"));
        if (looksStructured) {
            try {
                JSON.readTree(s);
                return s; // valid JSON already
            } catch (JsonProcessingException e) {
                // looked like JSON but was not: treat it as text below
            }
        }
        try {
            return JSON.writeValueAsString(s);
        } catch (JsonProcessingException e) {
            return "\"\""; // cannot happen for a String, but never crash the reply
        }
    }
}
