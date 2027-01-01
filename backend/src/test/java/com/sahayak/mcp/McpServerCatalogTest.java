package com.sahayak.mcp;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * The catalog is the menu of apps. The topic gate is the bouncer: only
 * messages that sound like GitHub get GitHub tools attached, so ordinary
 * chat never pays tokens for them.
 */
class McpServerCatalogTest {

    private final McpServerCatalog catalog = new McpServerCatalog();
    private final McpServerCatalog.McpApp github = catalog.byId("github").orElseThrow();

    @Test
    void githubIsOnTheMenuWithOnlyReadOnlyTools() {
        assertEquals(6, github.allowedTools().size());
        // No tool that writes: creating issues, pushing files, merging PRs.
        github.allowedTools().keySet().forEach(name ->
                assertFalse(name.startsWith("create_") || name.startsWith("push_")
                        || name.startsWith("merge_") || name.startsWith("delete_"),
                        "write tool leaked into allowlist: " + name));
    }

    @Test
    void messagesAboutGithubOpenTheGate() {
        assertTrue(catalog.topicMatches(github, "what's in the README of my repo"));
        assertTrue(catalog.topicMatches(github, "list my open PRs"));
        assertTrue(catalog.topicMatches(github, "how many commits did I make this week"));
        assertTrue(catalog.topicMatches(github, "Search GitHub for spring ai examples"));
    }

    @Test
    void ordinaryChatKeepsTheGateClosed() {
        assertFalse(catalog.topicMatches(github, "good morning"));
        assertFalse(catalog.topicMatches(github, "what is the weather in Delhi"));
        // Word boundaries: "report" and "print" must not count as "repo" / "PR".
        assertFalse(catalog.topicMatches(github, "send me the report"));
        assertFalse(catalog.topicMatches(github, "print this page"));
        assertFalse(catalog.topicMatches(github, null));
    }
}
