package com.sahayak.mcp;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.sahayak.integrations.ConnectionService;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertFalse;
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

    @Test
    void notConnectedWithoutOne() {
        when(connections.gitHubAccount(8L)).thenReturn(Optional.empty());
        assertFalse(service.connected(github, 8L));
    }
}
