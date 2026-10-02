package com.sahayak.mcp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/** The Integrations page trusts this shape: label, blurb, how to connect, active flag, tool list. */
class McpControllerTest {

    private final McpServerCatalog.McpApp github = new McpServerCatalog().byId("github").orElseThrow();

    @Test
    void mapsACatalogAppForThePage() {
        McpController.AppStatus status = McpController.toStatus(github, true);

        assertEquals("github", status.id());
        assertEquals("GitHub (extra powers)", status.label());
        assertTrue(status.active());
        assertEquals(6, status.tools().size());
        // our description travels with the tool name
        assertEquals("Your GitHub profile (login, name).",
                status.tools().stream().filter(t -> t.name().equals("get_me")).findFirst().orElseThrow().description());
    }

    @Test
    void inactiveAppsStillListTheirTools() {
        // A user without GitHub sees what they WOULD get, so the card is worth reading.
        McpController.AppStatus status = McpController.toStatus(github, false);
        assertFalse(status.active());
        assertEquals(6, status.tools().size());
    }

    @Test
    void everyAuthStyleHasPlainWords() {
        for (McpServerCatalog.Auth auth : McpServerCatalog.Auth.values()) {
            assertFalse(McpController.howToConnect(auth).isBlank(), "no sentence for " + auth);
        }
    }
}
