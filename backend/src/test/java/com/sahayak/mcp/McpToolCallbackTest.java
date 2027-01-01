package com.sahayak.mcp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * Tool answers must reach the engine as JSON: plain text wrapped in quotes,
 * real JSON untouched. The first test uses the exact GitHub reply that
 * crashed the live site.
 */
class McpToolCallbackTest {

    @Test
    void plainTextIsWrappedAsAJsonString() {
        assertEquals("\"successfully downloaded text file\"",
                McpToolCallback.asJson("successfully downloaded text file"));
    }

    @Test
    void jsonObjectPassesThroughUntouched() {
        assertEquals("{\"login\":\"prabal\"}", McpToolCallback.asJson("{\"login\":\"prabal\"}"));
    }

    @Test
    void jsonListPassesThroughUntouched() {
        // surrounding whitespace is trimmed, the JSON itself is not re-encoded
        assertEquals("[1,2]", McpToolCallback.asJson(" [1,2] "));
    }

    @Test
    void brokenJsonLookalikeIsTreatedAsText() {
        // starts and ends like JSON but is not valid -> quoted, never passed raw
        assertEquals("\"{oops}\"", McpToolCallback.asJson("{oops}"));
    }

    @Test
    void quotesAndLineBreaksAreEscaped() {
        assertEquals("\"line 1\\nsay \\\"hi\\\"\"", McpToolCallback.asJson("line 1\nsay \"hi\""));
    }

    @Test
    void nullBecomesAnEmptyJsonString() {
        assertEquals("\"\"", McpToolCallback.asJson(null));
    }

    @Test
    void theCallPathUsesTheWrapper() {
        // End to end through the plug: the executor's raw "ok" leaves as JSON "ok".
        McpToolCallback plug = new McpToolCallback("github_get_me", "Your profile.",
                "{\"type\":\"object\"}", "get_me", (name, args) -> "ok");
        assertEquals("\"ok\"", plug.call("{}"));
    }
}
