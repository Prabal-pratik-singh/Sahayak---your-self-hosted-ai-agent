package com.sahayak.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The server can answer in two ways: plain JSON, or an "event stream" where
 * each message sits on a line starting with "data:". These tests make sure
 * we always pull out the one reply that belongs to the request we sent.
 */
class McpWireClientTest {

    @Test
    void plainJsonIsReturnedUntouched() {
        // No "data:" lines at all -> the body already IS the reply.
        String body = "{\"jsonrpc\":\"2.0\",\"id\":7,\"result\":{}}";
        assertEquals(body, McpWireClient.extractJsonRpc(body, 7));
    }

    @Test
    void eventStreamPicksTheLineWithOurRequestId() {
        // Two replies in one stream; we asked with id 2, so we want the second.
        String body = "event: message\n"
                + "data: {\"jsonrpc\":\"2.0\",\"id\":1,\"result\":\"old\"}\n"
                + "\n"
                + "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":\"ours\"}\n";
        assertEquals("{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":\"ours\"}",
                McpWireClient.extractJsonRpc(body, 2));
    }

    @Test
    void eventStreamFallsBackToTheLastDataLine() {
        // No line carries our id (some servers omit it) -> take the last one.
        String body = "data: {\"first\":true}\ndata: {\"last\":true}\n";
        assertEquals("{\"last\":true}", McpWireClient.extractJsonRpc(body, 99));
    }

    @Test
    void emptyReplyIsAnError() {
        // A blank body must fail loudly, not be parsed as "nothing happened".
        assertThrows(IllegalStateException.class, () -> McpWireClient.extractJsonRpc("", 1));
        assertThrows(IllegalStateException.class, () -> McpWireClient.extractJsonRpc(null, 1));
    }

    @Test
    void fileAnswersIncludeTheEmbeddedResourceText() throws Exception {
        // GitHub's real shape: a short note, then the file as a "resource" part.
        JsonNode result = new ObjectMapper().readTree("""
            {"content":[
              {"type":"text","text":"successfully downloaded text file (SHA: b632)"},
              {"type":"resource","resource":{"uri":"repo://x/README.md","mimeType":"text/plain","text":"# Sahayak\\nhello"}}
            ]}
            """);
        assertEquals("successfully downloaded text file (SHA: b632)\n# Sahayak\nhello",
                McpWireClient.joinContent(result));
    }

    @Test
    void binaryResourcesAreNamedNotDumped() throws Exception {
        JsonNode result = new ObjectMapper().readTree("""
            {"content":[{"type":"resource","resource":{"uri":"repo://x/logo.png","blob":"AAAA"}}]}
            """);
        assertEquals("[binary content from repo://x/logo.png not shown]", McpWireClient.joinContent(result));
    }

    @Test
    void hugeAnswersAreCapped() throws Exception {
        // 20,000 characters in -> the first 12,000 plus an honest note about the rest.
        String big = "x".repeat(20_000);
        JsonNode result = new ObjectMapper().readTree("{\"content\":[{\"type\":\"text\",\"text\":\"" + big + "\"}]}");
        String out = McpWireClient.joinContent(result);
        assertTrue(out.startsWith("x".repeat(12_000)));
        assertTrue(out.endsWith("8000 more characters not shown]"));
    }
}
