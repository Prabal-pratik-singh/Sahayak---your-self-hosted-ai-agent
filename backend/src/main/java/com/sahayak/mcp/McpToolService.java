package com.sahayak.mcp;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.sahayak.integrations.ConnectionService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.http.client.ClientHttpRequestFactoryBuilder;
import org.springframework.boot.http.client.ClientHttpRequestFactorySettings;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HexFormat;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * The conductor — the only class the rest of Sahayak talks to about MCP.
 *
 * Question it answers, once per message: "user N just said X — which MCP
 * tools, if any, should ride along?" The answer follows the safety rules that
 * Phase 0's measurements made mandatory:
 *
 *   1. GATE   — the message must look like it is about the app (catalog
 *               topics). Ordinary chat pays zero tokens for MCP.
 *   2. TOKEN  — the user must actually have the app connected; their token,
 *               nobody else's. No connection → no tools, no cost.
 *   3. DIAL   — handshake + tool menu, then CACHED for 30 minutes, so we don't
 *               pay two extra round trips on every message.
 *   4. FILTER — only allowlisted tools survive, wearing OUR descriptions and
 *               the trimmed input forms.
 *
 * Failures stay honest and small: a stale session is redialled once, silently;
 * a rejected token turns every call into a plain "reconnect GitHub" answer for
 * the model to relay — never a stack trace, never a crash of the whole reply.
 */
@Service
public class McpToolService {

    private static final Logger log = LoggerFactory.getLogger(McpToolService.class);
    private static final Duration SESSION_TTL = Duration.ofMinutes(30);
    /** The chat waits while we talk to the server, so give up soon and answer without its tools. */
    private static final Duration CONNECT_LIMIT = Duration.ofSeconds(5);
    private static final Duration ANSWER_LIMIT = Duration.ofSeconds(15);

    /** One dialled server: the live wire, its imported (filtered+trimmed) menu, and its age. */
    private record Session(McpWireClient wire, List<ImportedTool> tools, Instant dialledAt) {
        boolean stale() {
            return dialledAt.plus(SESSION_TTL).isBefore(Instant.now());
        }
    }

    /** One tool after import: server's real name + what we will show the model. */
    private record ImportedTool(String realName, String prefixedName, String description, String schemaJson) {
    }

    private final McpServerCatalog catalog;
    private final ConnectionService connections;
    private final ObjectMapper json;
    private final RestClient http;
    private final ConcurrentHashMap<String, Session> sessions = new ConcurrentHashMap<>();

    @Autowired
    public McpToolService(McpServerCatalog catalog, ConnectionService connections,
                          ObjectMapper json, RestClient.Builder restClientBuilder) {
        this(catalog, connections, json, restClientBuilder, CONNECT_LIMIT, ANSWER_LIMIT);
    }

    /** With other time limits, so tests don't have to wait for the real ones. */
    McpToolService(McpServerCatalog catalog, ConnectionService connections, ObjectMapper json,
                   RestClient.Builder restClientBuilder, Duration connectLimit, Duration answerLimit) {
        this.catalog = catalog;
        this.connections = connections;
        this.json = json;
        this.http = restClientBuilder
                .requestFactory(ClientHttpRequestFactoryBuilder.detect().build(
                        ClientHttpRequestFactorySettings.defaults()
                                .withConnectTimeout(connectLimit)
                                .withReadTimeout(answerLimit)))
                .build();
    }

    /** The one public question: which MCP tools should this message carry? */
    public List<ToolCallback> toolsFor(Long userId, String message) {
        List<ToolCallback> out = new ArrayList<>();
        for (McpServerCatalog.McpApp app : catalog.all()) {
            if (!catalog.topicMatches(app, message)) {
                continue; // rule 1: not about this app — costs nothing
            }
            Optional<String> token = tokenFor(app, userId);
            if (token.isEmpty()) {
                continue; // rule 2: not connected — costs nothing
            }
            try {
                out.addAll(callbacksFor(app, userId, token.get()));
            } catch (McpWireClient.AuthRejected e) {
                log.warn("MCP '{}' rejected user {}'s token", app.id(), userId);
            } catch (Exception e) {
                // an unreachable app must never sink the whole chat message
                log.warn("MCP '{}' unavailable: {}", app.id(), e.getMessage());
            }
        }
        return out;
    }

    /**
     * Drops a user's open sessions. Each one holds their login, so this runs as
     * soon as they disconnect an app or connect it with another account.
     */
    public void forget(Long userId) {
        sessions.keySet().removeIf(key -> key.contains(":u" + userId + ":"));
    }

    /** Every 10 minutes: sessions nobody has used lately shouldn't keep a login in memory. */
    @Scheduled(fixedDelay = 600_000, initialDelay = 600_000)
    public void forgetStale() {
        sessions.values().removeIf(Session::stale);
    }

    /** How many logins are in memory right now (for tests). */
    int openSessions() {
        return sessions.size();
    }

    /** Is this app switched on for the user, i.e. do they have the login it needs? Used by the Integrations page. */
    public boolean connected(McpServerCatalog.McpApp app, Long userId) {
        return tokenFor(app, userId).isPresent();
    }

    /** Where the login for this app comes from (per user, always). */
    private Optional<String> tokenFor(McpServerCatalog.McpApp app, Long userId) {
        return switch (app.auth()) {
            case GITHUB_CONNECTION -> connections.gitHubAccount(userId)
                    .map(ConnectionService.GitHubAccount::accessToken);
        };
    }

    private List<ToolCallback> callbacksFor(McpServerCatalog.McpApp app, Long userId, String token) {
        // key includes a token fingerprint: reconnecting as a DIFFERENT GitHub
        // account must never reuse the old account's live session
        String key = app.id() + ":u" + userId + ":" + fingerprint(token);
        Session session = openSession(key, app, token);

        List<ToolCallback> callbacks = new ArrayList<>();
        for (ImportedTool tool : session.tools()) {
            callbacks.add(new McpToolCallback(
                    tool.prefixedName(), tool.description(), tool.schemaJson(), tool.realName(),
                    (realName, args) -> callWithRedial(key, session, app, token, realName, args)));
        }
        return callbacks;
    }

    /**
     * Dialling is slow, so it happens outside the map: inside it, one silent
     * server could block everybody's messages. Two messages at the same moment
     * may dial twice, which is harmless.
     */
    private Session openSession(String key, McpServerCatalog.McpApp app, String token) {
        Session known = sessions.get(key);
        if (known != null && !known.stale()) {
            return known;
        }
        Session fresh = dial(app, token);
        sessions.put(key, fresh);
        return fresh;
    }

    /** Runs one tool; a stale session gets ONE silent redial, then honest text. */
    private String callWithRedial(String key, Session session, McpServerCatalog.McpApp app, String token,
                                  String realName, String args) {
        try {
            // a newer session may have been dialled since this message started
            return sessions.getOrDefault(key, session).wire().callTool(realName, args);
        } catch (McpWireClient.SessionExpired first) {
            log.info("MCP '{}' session expired — redialling once", app.id());
            try {
                Session fresh = dial(app, token);
                sessions.put(key, fresh);
                return fresh.wire().callTool(realName, args);
            } catch (Exception e) {
                return "ERROR: " + app.label() + " hung up mid-conversation. Please try again.";
            }
        } catch (McpWireClient.AuthRejected e) {
            return "ERROR: the " + app.label() + " connection was rejected — the user should "
                    + "reconnect it on the Integrations page.";
        }
    }

    /** The expensive part (handshake + menu + import), done rarely and cached. */
    private Session dial(McpServerCatalog.McpApp app, String token) {
        McpWireClient wire = new McpWireClient(http, json, app.url(), token);
        wire.handshake();

        List<ImportedTool> imported = new ArrayList<>();
        for (JsonNode raw : wire.listTools()) {
            String realName = raw.path("name").asText();
            String ourDescription = app.allowedTools().get(realName);
            if (ourDescription == null) {
                continue; // rule 4: not on the allowlist — the model never sees it
            }
            imported.add(new ImportedTool(
                    realName,
                    app.id() + "_" + realName,
                    ourDescription,
                    McpSchemaTrimmer.trim(raw.path("inputSchema")).toString()));
        }
        // Servers rename tools over time (GitHub merged get_pull_request into
        // pull_request_read). Say so in the log instead of silently importing fewer.
        List<String> missing = new ArrayList<>(app.allowedTools().keySet());
        imported.forEach(t -> missing.remove(t.realName()));
        if (!missing.isEmpty()) {
            log.warn("MCP '{}': allowlisted but not offered by the server: {}", app.id(), missing);
        }
        log.info("MCP '{}': dialled, imported {} allowlisted tool(s)", app.id(), imported.size());
        return new Session(wire, List.copyOf(imported), Instant.now());
    }

    private static String fingerprint(String token) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest, 0, 4);
        } catch (Exception e) {
            return Integer.toHexString(token.hashCode());
        }
    }
}
