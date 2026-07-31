package com.sahayak.integrations.github;

import com.sahayak.activity.ActivityService;
import org.springframework.ai.tool.annotation.Tool;
import org.springframework.ai.tool.annotation.ToolParam;
import org.springframework.web.client.RestClientResponseException;

/**
 * GitHub tools handed to the LLM — one instance per request, bound to the
 * current user's own GitHub account.
 */
public class GitHubTools {

    private final GitHubService gitHubService;
    private final String token;
    private final ActivityService activity;
    private final Long userId;

    public GitHubTools(GitHubService gitHubService, String token, ActivityService activity, Long userId) {
        this.gitHubService = gitHubService;
        this.token = token;
        this.activity = activity;
        this.userId = userId;
    }

    @Tool(description = """
            Create an issue in one of the user's GitHub repositories. \
            Only call after the user has confirmed the repository, title and body \
            in this conversation, or when executing an already-approved scheduled task.""")
    public String createGitHubIssue(
            @ToolParam(description = "Repository as 'owner/name', e.g. 'prabal/sahayak'") String repo,
            @ToolParam(description = "Issue title") String title,
            @ToolParam(description = "Issue body (Markdown allowed)") String body) {
        try {
            String url = gitHubService.createIssue(token, repo.trim(), title, body);
            activity.record(userId, "github", "Created a GitHub issue in " + repo.trim());
            return "Created GitHub issue: " + url;
        } catch (RestClientResponseException e) {
            return "ERROR: GitHub refused (" + e.getStatusCode() + "): " + shorten(e.getResponseBodyAsString());
        } catch (Exception e) {
            return "ERROR: could not create the issue: " + e.getMessage();
        }
    }

    @Tool(description = "List the user's most recently updated GitHub repositories (name + description).")
    public String listMyGitHubRepos() {
        try {
            GitHubService.Repo[] repos = gitHubService.listRepos(token);
            if (repos.length == 0) {
                return "No repositories found for this account.";
            }
            StringBuilder sb = new StringBuilder();
            for (GitHubService.Repo r : repos) {
                sb.append("- ").append(r.fullName());
                if (r.description() != null && !r.description().isBlank()) {
                    sb.append(" — ").append(r.description());
                }
                sb.append('\n');
            }
            return sb.toString().trim();
        } catch (Exception e) {
            return "ERROR: could not list repositories: " + e.getMessage();
        }
    }

    @Tool(description = """
            Search GitHub issues and pull requests. Build a GitHub search query, \
            e.g. 'repo:owner/name is:open label:bug' or 'assignee:me is:issue'.""")
    public String searchGitHubIssues(
            @ToolParam(description = "GitHub issue-search query") String query) {
        try {
            return gitHubService.searchIssues(token, query);
        } catch (Exception e) {
            return "ERROR: could not search GitHub: " + e.getMessage();
        }
    }

    @Tool(description = """
            Count the commits in one of the user's GitHub repositories — either all \
            commits or only the connected user's own. Use for "how many commits do I \
            have?". If the repository wasn't named, call listMyGitHubRepos first and \
            pick the obvious one or ask.""")
    public String countGitHubCommits(
            @ToolParam(description = "Repository as 'owner/name'") String repo,
            @ToolParam(description = "true = only the connected user's commits; false = all commits") boolean onlyMine) {
        try {
            String author = onlyMine ? gitHubService.account(token).login() : null;
            int count = gitHubService.countCommits(token, repo.trim(), author);
            return (onlyMine ? "Commits by " + author : "Total commits") + " in " + repo.trim() + ": " + count;
        } catch (RestClientResponseException e) {
            return "ERROR: GitHub refused (" + e.getStatusCode() + "): " + shorten(e.getResponseBodyAsString());
        } catch (Exception e) {
            return "ERROR: could not count commits: " + e.getMessage();
        }
    }

    @Tool(description = """
            Count the user's commits across ALL their GitHub repositories at once. \
            Use this for "how many commits do I have on GitHub?" — do NOT count repo \
            by repo yourself. Report the total AND the note about what is counted.""")
    public String countAllMyGitHubCommits(
            @ToolParam(description = "true = only commits authored by the connected user; false = every commit in their repos") boolean onlyMine) {
        try {
            String author = onlyMine ? gitHubService.account(token).login() : null;
            var perRepo = gitHubService.countCommitsEverywhere(token, author);
            int total = perRepo.stream().mapToInt(GitHubService.RepoCommits::commits).sum();

            StringBuilder sb = new StringBuilder();
            sb.append(onlyMine ? "Commits authored by " + author : "All commits")
                    .append(" across ").append(perRepo.size()).append(" repositories: ")
                    .append(total).append(" total.\n");
            perRepo.stream()
                    .sorted((a, b) -> Integer.compare(b.commits(), a.commits()))
                    .forEach(r -> sb.append("- ").append(r.repo()).append(": ").append(r.commits()).append('\n'));
            // GitHub's own profile number is not this number; say so rather than
            // let the user think one of them is broken.
            sb.append("\nNote to tell the user: this counts commits on each repository's MAIN branch. ")
                    .append("Commits on other branches are not included, and the \"contributions\" figure on a ")
                    .append("GitHub profile is a different measure — it also counts issues, pull requests and ")
                    .append("reviews, so it is normally higher.");
            return sb.toString();
        } catch (RestClientResponseException e) {
            return "ERROR: GitHub refused (" + e.getStatusCode() + "): " + shorten(e.getResponseBodyAsString());
        } catch (Exception e) {
            return "ERROR: could not count commits: " + e.getMessage();
        }
    }

    @Tool(description = "List the most recent commits in one of the user's GitHub repositories (message, author, date).")
    public String listGitHubCommits(
            @ToolParam(description = "Repository as 'owner/name'") String repo,
            @ToolParam(description = "How many commits to show, 1-20 (default 10)") Integer limit) {
        try {
            return gitHubService.listCommits(token, repo.trim(), limit == null ? 10 : limit);
        } catch (RestClientResponseException e) {
            return "ERROR: GitHub refused (" + e.getStatusCode() + "): " + shorten(e.getResponseBodyAsString());
        } catch (Exception e) {
            return "ERROR: could not list commits: " + e.getMessage();
        }
    }

    private static String shorten(String body) {
        if (body == null) {
            return "";
        }
        return body.length() <= 300 ? body : body.substring(0, 300) + "…";
    }
}
