package com.sahayak.mcp;

import com.sahayak.auth.AuthenticatedUser;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * What the Integrations page shows under "Extra powers via MCP": every app in
 * the catalog, whether it is switched on for THIS user, how it switches on,
 * and the exact tools it adds. Read-only — connecting still happens through
 * the app's own card (GitHub today), so there is nothing here to abuse.
 */
@RestController
@RequestMapping("/api")
public class McpController {

    /** One tool as the page lists it: the server's name and OUR description. */
    public record Tool(String name, String description) {
    }

    /** One catalog app as the page shows it. */
    public record AppStatus(String id, String label, String blurb, String howToConnect,
                            boolean active, List<Tool> tools) {
    }

    private final McpServerCatalog catalog;
    private final McpToolService service;

    public McpController(McpServerCatalog catalog, McpToolService service) {
        this.catalog = catalog;
        this.service = service;
    }

    @GetMapping("/mcp/apps")
    public List<AppStatus> apps(Authentication auth) {
        Long userId = AuthenticatedUser.from(auth).id();
        return catalog.all().stream()
                .map(app -> toStatus(app, service.connected(app, userId)))
                .toList();
    }

    /** Pure mapping, kept separate so it can be unit-tested without a login. */
    static AppStatus toStatus(McpServerCatalog.McpApp app, boolean active) {
        List<Tool> tools = app.allowedTools().entrySet().stream()
                .map(e -> new Tool(e.getKey(), e.getValue()))
                .toList();
        return new AppStatus(app.id(), app.label(), app.blurb(), howToConnect(app.auth()), active, tools);
    }

    /** Plain words for the page. A new Auth style will not compile until it gets a sentence here. */
    static String howToConnect(McpServerCatalog.Auth auth) {
        return switch (auth) {
            case GITHUB_CONNECTION -> "Switches on by itself once GitHub is connected above.";
        };
    }
}
