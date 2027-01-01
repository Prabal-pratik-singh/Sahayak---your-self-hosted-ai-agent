package com.sahayak.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientResponseException;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * The protocol speaker — the Java twin of the Phase-0 probe script.
 *
 * MCP is JSON-RPC 2.0 over plain HTTP POST ("Streamable HTTP"): every request
 * is a small JSON envelope {jsonrpc, id, method, params}, every answer is
 * {jsonrpc, id, result|error}. Sahayak needs exactly four verbs:
 *
 *   initialize                 "hello, I speak version X"   → server info + session ticket
 *   notifications/initialized  "handshake done"             → (no reply body)
 *   tools/list                 "what can you do?"           → the tool menu
 *   tools/call                 "run tool N with these args" → the tool's answer
 *
 * One instance = one live conversation with one server on one user's token.
 * The session ticket (Mcp-Session-Id header) handed to us on hello must be
 * echoed on every later request — losing it is like hanging up the phone.
 *
 * Deliberately hand-written instead of pulling in the MCP SDK: this subset is
 * ~200 readable lines on the same RestClient the GitHub integration already
 * uses. If Sahayak ever needs server-push features, swap this one class for
 * the SDK — nothing else in com.sahayak.mcp knows about the wire.
 */
public class McpWireClient {

    /** The MCP dialect we speak — the one Phase 0 proved against GitHub live. */
    static final String PROTOCOL_VERSION = "2025-06-18";

    /** Longest tool answer we hand to the model (~3k tokens). Files can be huge; budgets are not. */
    static final int MAX_ANSWER_CHARS = 12_000;

    /** The server says our session ticket went stale (they expire server-side). */
    public static class SessionExpired extends RuntimeException {
        SessionExpired() {
            super("MCP session expired");
        }
    }

    /** The token was rejected — the user has to reconnect the app. */
    public static class AuthRejected extends RuntimeException {
        AuthRejected() {
            super("MCP server rejected the stored login");
        }
    }

    private final RestClient http;
    private final ObjectMapper json;
    private final String url;
    private final String bearerToken;
    private final AtomicLong nextId = new AtomicLong(1);
    private volatile String sessionId; // the ticket; null until the handshake

    public McpWireClient(RestClient http, ObjectMapper json, String url, String bearerToken) {
        this.http = http;
        this.json = json;
        this.url = url;
        this.bearerToken = bearerToken;
    }

    /** Says hello and remembers the session ticket. Call once, before anything else. */
    public synchronized void handshake() {
        send("initialize", Map.of(
                "protocolVersion", PROTOCOL_VERSION,
                "capabilities", Map.of(),
                "clientInfo", Map.of("name", "sahayak", "version", "0.4")));
        // politeness the spec requires: confirm we finished the handshake
        notifyServer("notifications/initialized");
    }

    /** "What can you do?" — the raw tool menu (each entry: name, description, inputSchema). */
    public List<JsonNode> listTools() {
        JsonNode result = send("tools/list", Map.of());
        List<JsonNode> tools = new ArrayList<>();
        result.path("tools").forEach(tools::add);
        return tools;
    }

    /**
     * Runs one tool. The model hands us arguments as a JSON string; we pass them
     * through untouched and return the tool's text answer. MCP flags tool-side
     * failures with isError=true instead of an HTTP error, so the model gets to
     * read what went wrong and try differently — same philosophy as our own
     * tools returning "ERROR: ..." strings.
     */
    public String callTool(String toolName, String argumentsJson) {
        try {
            JsonNode args = (argumentsJson == null || argumentsJson.isBlank())
                    ? json.createObjectNode()
                    : json.readTree(argumentsJson);
            JsonNode result = send("tools/call", Map.of("name", toolName, "arguments", args));
            String answer = joinContent(result);
            return result.path("isError").asBoolean(false) ? "ERROR from the app: " + answer : answer;
        } catch (SessionExpired | AuthRejected e) {
            throw e; // the layer above decides: redial, or tell the user to reconnect
        } catch (Exception e) {
            return "ERROR: could not reach the app: " + e.getMessage();
        }
    }

    /**
     * Turns MCP's list of content parts into one text answer. Two flavours matter:
     *   - "text"     → the words themselves;
     *   - "resource" → a file the server embeds (uri + mimeType + text or blob).
     *     GitHub's get_file_contents answers this way: a one-line "downloaded"
     *     note as text, then the whole file as a resource. Reading only the
     *     text part is how the model "confirmed the file exists" but never saw it.
     * Binary blobs are named, not dumped. The whole answer is capped so one
     * huge file cannot swallow the user's token budget.
     */
    static String joinContent(JsonNode result) {
        StringBuilder text = new StringBuilder();
        for (JsonNode part : result.path("content")) {
            String piece;
            if (part.hasNonNull("text")) {
                piece = part.get("text").asText();
            } else if (part.hasNonNull("resource")) {
                JsonNode res = part.get("resource");
                piece = res.hasNonNull("text")
                        ? res.get("text").asText()
                        : "[binary content from " + res.path("uri").asText("the app") + " not shown]";
            } else {
                continue; // images, audio, unknown parts: nothing the model can read as text
            }
            if (!text.isEmpty()) {
                text.append('\n');
            }
            text.append(piece);
        }
        String answer = text.isEmpty() ? result.toString() : text.toString();
        if (answer.length() > MAX_ANSWER_CHARS) {
            int hidden = answer.length() - MAX_ANSWER_CHARS;
            answer = answer.substring(0, MAX_ANSWER_CHARS) + "\n[… " + hidden + " more characters not shown]";
        }
        return answer;
    }

    // ---------- the wire itself ----------

    /** Posts one JSON-RPC request, returns its "result" part. */
    private JsonNode send(String method, Object params) {
        long id = nextId.getAndIncrement();
        Map<String, Object> envelope = new LinkedHashMap<>();
        envelope.put("jsonrpc", "2.0");
        envelope.put("id", id);
        envelope.put("method", method);
        envelope.put("params", params);

        ResponseEntity<String> response = post(envelope);
        String ticket = response.getHeaders().getFirst("Mcp-Session-Id");
        if (ticket != null) {
            sessionId = ticket; // server handed us (or refreshed) the ticket
        }

        try {
            JsonNode node = json.readTree(extractJsonRpc(response.getBody(), id));
            if (node.has("error")) {
                throw new IllegalStateException("MCP error: " + node.get("error").path("message").asText());
            }
            return node.path("result");
        } catch (java.io.IOException e) {
            throw new IllegalStateException("MCP server sent an unreadable reply", e);
        }
    }

    /** Fire-and-forget notification: no id, no reply body expected (server says 202). */
    private void notifyServer(String method) {
        post(Map.of("jsonrpc", "2.0", "method", method));
    }

    private ResponseEntity<String> post(Map<String, Object> body) {
        try {
            return http.post()
                    .uri(url)
                    .headers(h -> {
                        h.set(HttpHeaders.AUTHORIZATION, "Bearer " + bearerToken);
                        // answers may arrive as plain JSON or as an event stream
                        h.set(HttpHeaders.ACCEPT, "application/json, text/event-stream");
                        h.set("MCP-Protocol-Version", PROTOCOL_VERSION);
                        if (sessionId != null) {
                            h.set("Mcp-Session-Id", sessionId);
                        }
                    })
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(body)
                    .retrieve()
                    .toEntity(String.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            if (status == 401 || status == 403) {
                throw new AuthRejected();
            }
            if (status == 404 && sessionId != null) {
                throw new SessionExpired(); // spec: stale ticket answers 404 — redial
            }
            throw e;
        }
    }

    /**
     * Servers may wrap the answer in Server-Sent-Events framing:
     *
     *   event: message
     *   data: {...json-rpc...}
     *
     * sometimes with unrelated notification lines first. This digs out the data
     * line whose id matches OUR request. Package-private and static so the unit
     * test can feed it captured wire text directly.
     */
    static String extractJsonRpc(String body, long expectedId) {
        if (body == null || body.isBlank()) {
            throw new IllegalStateException("MCP server sent an empty reply");
        }
        if (body.lines().noneMatch(line -> line.startsWith("data:"))) {
            return body; // plain JSON, nothing to unwrap
        }
        String fallback = null;
        for (String line : body.lines().toList()) {
            if (!line.startsWith("data:")) {
                continue;
            }
            String data = line.substring(5).trim();
            if (data.contains("\"id\":" + expectedId)) {
                return data;
            }
            fallback = data;
        }
        if (fallback == null) {
            throw new IllegalStateException("MCP event stream held no data");
        }
        return fallback;
    }
}
