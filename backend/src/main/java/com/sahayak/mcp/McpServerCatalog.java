package com.sahayak.mcp;

import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.regex.Pattern;

/**
 * The menu of MCP apps Sahayak knows how to plug into.
 *
 * "Adding an app" to Sahayak = adding one entry here (plus, for apps that need
 * a pasted key, a connect card later). No new Java per app — that is the whole
 * point of speaking MCP.
 *
 * Every entry is deliberately strict, because Phase 0 measured why it must be:
 * GitHub's server offers 44 tools whose raw descriptions cost ~30,000 tokens —
 * nearly four minutes of the site's entire AI budget — if attached naively.
 * So each entry carries:
 *
 *   - an ALLOWLIST of at most 8 tools, never "everything";
 *   - OUR OWN one-line description per tool (short, and safe: a malicious or
 *     compromised server can't smuggle instructions to the model through
 *     descriptions we didn't write);
 *   - a TOPICS pattern — the tools only board a message that looks like it is
 *     about this app, so ordinary chat pays zero tokens for it.
 *
 * Known trade-off of topic gating: a follow-up like "and the second one?" may
 * not mention the app and then arrives without the tools. Acceptable for the
 * pilot; the fix (remembering the last gate per conversation) can come later.
 */
@Component
public class McpServerCatalog {

    /** How a catalog app authenticates. More styles arrive with later phases. */
    public enum Auth {
        /** Reuses the token from the user's existing GitHub connection. */
        GITHUB_CONNECTION,
    }

    /**
     * One plug in the menu.
     *
     * @param id           short stable key, e.g. "github"
     * @param label        what users see, e.g. "GitHub (extra powers)"
     * @param blurb        one sentence for the Integrations page
     * @param url          the server's MCP endpoint
     * @param auth         where the login token comes from
     * @param topics       messages matching this may carry the app's tools
     * @param allowedTools tool name → OUR one-line description shown to the model
     */
    public record McpApp(String id, String label, String blurb, String url, Auth auth,
                         Pattern topics, Map<String, String> allowedTools) {
    }

    private static final Map<String, McpApp> APPS = new LinkedHashMap<>();

    static {
        // ---- GitHub (pilot) --------------------------------------------------
        // Six READ-ONLY tools chosen to complement the hand-written GitHubTools
        // (which already create issues, list repos, count commits). Read-only on
        // purpose: a pilot should not be able to change anything.
        Map<String, String> githubTools = new LinkedHashMap<>();
        githubTools.put("get_me", "Your GitHub profile (login, name).");
        githubTools.put("search_repositories", "Search all of GitHub for repositories by keywords.");
        githubTools.put("search_code", "Search code across GitHub repositories.");
        githubTools.put("get_file_contents", "Read a file, or list a folder, inside a repository.");
        githubTools.put("list_pull_requests", "List a repository's pull requests.");
        githubTools.put("pull_request_read", "Details, files, diff, status or reviews of one pull request.");

        APPS.put("github", new McpApp(
                "github",
                "GitHub (extra powers)",
                "Read files, search code and repos, and look at pull requests through GitHub's official MCP server.",
                "https://api.githubcopilot.com/mcp/",
                Auth.GITHUB_CONNECTION,
                Pattern.compile("(?i)\\b(github|repo|repos|repositor\\w*|pull.?requests?|prs?|issues?"
                        + "|readme|branch\\w*|commits?|merge\\w*)\\b"),
                Map.copyOf(githubTools)));
    }

    public List<McpApp> all() {
        return List.copyOf(APPS.values());
    }

    public Optional<McpApp> byId(String id) {
        return Optional.ofNullable(APPS.get(id));
    }

    /** Does this message look like it is about this app? (the token-saving gate) */
    public boolean topicMatches(McpApp app, String message) {
        return message != null && app.topics().matcher(message).find();
    }
}
