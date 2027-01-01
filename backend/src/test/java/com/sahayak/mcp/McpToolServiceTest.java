package com.sahayak.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sahayak.integrations.ConnectionService;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** "Switched on" means exactly one thing today: the user has GitHub connected. */
class McpToolServiceTest {

    private final McpServerCatalog catalog = new McpServerCatalog();
    private final ConnectionService connections = mock(ConnectionService.class);
    private final McpToolService service =
            new McpToolService(catalog, connections, new ObjectMapper(), RestClient.builder());
    private final McpServerCatalog.McpApp github = catalog.byId("github").orElseThrow();

    @Test
    void connectedWhenTheUserHasAGithubLogin() {
        when(connections.gitHubAccount(7L))
                .thenReturn(Optional.of(new ConnectionService.GitHubAccount("gho_test", "prabal")));
        assertTrue(service.connected(github, 7L));
    }

    /** The server picks up the phone but never speaks. The chat must carry on without its tools. */
    @Test
    void aSilentServerDoesNotFreezeTheChat() throws Exception {
        when(connections.gitHubAccount(7L))
                .thenReturn(Optional.of(new ConnectionService.GitHubAccount("gho_test", "prabal")));
        try (var silent = new java.net.ServerSocket(0)) {
            var service = serviceFor("http://localhost:" + silent.getLocalPort() + "/");
            var tools = assertTimeoutPreemptively(Duration.ofSeconds(5),
                    () -> service.toolsFor(7L, "list my open PRs on github"));
            assertTrue(tools.isEmpty());
        }
    }

    private McpToolService serviceFor(String url) {
        var fake = new McpServerCatalog.McpApp(github.id(), github.label(), github.blurb(), url, github.auth(),
                github.topics(), github.allowedTools());
        var menu = mock(McpServerCatalog.class);
        when(menu.all()).thenReturn(java.util.List.of(fake));
        when(menu.topicMatches(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any())).thenReturn(true);
        return new McpToolService(menu, connections, new ObjectMapper(), RestClient.builder(),
                Duration.ofSeconds(1), Duration.ofMillis(500));
    }

    /** Each open session holds the user's GitHub login, so disconnecting must remove it. */
    @Test
    void disconnectingForgetsTheLogin() throws Exception {
        when(connections.gitHubAccount(7L))
                .thenReturn(Optional.of(new ConnectionService.GitHubAccount("gho_test", "prabal")));
        HttpServer server = HttpServer.create(new InetSocketAddress("localhost", 0), 0);
        server.createContext("/", exchange -> {
            String asked = new String(exchange.getRequestBody().readAllBytes(), StandardCharsets.UTF_8);
            String result = asked.contains("tools/list")
                    ? "{\"tools\":[{\"name\":\"get_me\",\"inputSchema\":{\"type\":\"object\"}}]}"
                    : "{\"content\":[{\"type\":\"text\",\"text\":\"prabal\"}]}";
            byte[] body = ("{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":" + result + "}").getBytes(StandardCharsets.UTF_8);
            exchange.getResponseHeaders().add("Content-Type", "application/json");
            exchange.sendResponseHeaders(200, body.length);
            exchange.getResponseBody().write(body);
            exchange.close();
        });
        server.start();
        try {
            var service = serviceFor("http://localhost:" + server.getAddress().getPort() + "/");
            var tools = service.toolsFor(7L, "who am I on github");
            assertEquals(1, tools.size());
            assertEquals(1, service.openSessions());

            service.forget(7L);

            assertEquals(0, service.openSessions());
            assertEquals("\"prabal\"", tools.get(0).call("{}"), "a message already on its way still finishes");
        } finally {
            server.stop(0);
        }
    }

    @Test
    void notConnectedWithoutOne() {
        when(connections.gitHubAccount(8L)).thenReturn(Optional.empty());
        assertFalse(service.connected(github, 8L));
    }
}
