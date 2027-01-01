package com.sahayak.agent;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;
import org.springframework.ai.tool.metadata.ToolMetadata;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.function.Supplier;

/**
 * What ONE message (or one scheduled task) has already done in the real world.
 *
 * When an engine fails, Sahayak normally starts the message again on another
 * engine. That is only safe while nothing has happened yet: if the first engine
 * already sent the email, starting again sends it twice. So every tool is
 * wrapped here, and once one of them has DONE something, the message is never
 * started again. The person is told what was done instead.
 */
final class TurnActions {

    /**
     * Tools that may safely run twice: they only look something up, or make a
     * picture nobody else sees. Every tool NOT listed counts as an action, so a
     * new tool is treated as risky until someone decides otherwise.
     */
    private static final Set<String> SAFE_TO_REPEAT = Set.of(
            "getWeather", "searchWikipedia", "searchWeb", "fetchWebPage",
            "listNotes", "listScheduledTasks", "generateImage",
            "listMyGitHubRepos", "searchGitHubIssues", "listGitHubCommits",
            "countGitHubCommits", "countAllMyGitHubCommits", "listUpcomingCalendarEvents");

    private static final int MAX_RESULT_CHARS = 300;
    private static final ObjectMapper JSON = new ObjectMapper();

    /** One line per action, written when it starts and replaced by its answer when it ends. */
    private final List<String> happened = new ArrayList<>();
    private boolean closed;

    /** True once an action has STARTED. A send that timed out may still have gone out. */
    synchronized boolean any() {
        return !happened.isEmpty();
    }

    /**
     * No more actions from now on. Called when we give up waiting and tell the
     * person to try again: a slow engine must not send the email after that.
     */
    synchronized void close() {
        closed = true;
    }

    /** What the person reads when the engine stopped after doing something. */
    synchronized String stoppedEarly() {
        return "The AI stopped before finishing its reply. I did not start over, because that could do "
                + "the same thing twice. This is what happened so far:\n- " + String.join("\n- ", happened)
                + "\n\nAnything not listed here was not done.";
    }

    /** Wraps the tools so that an action is noticed the moment it starts. */
    ToolCallback[] watch(ToolCallback... tools) {
        return Arrays.stream(tools)
                .map(tool -> SAFE_TO_REPEAT.contains(tool.getToolDefinition().name()) ? tool : new Watched(tool))
                .toArray(ToolCallback[]::new);
    }

    /**
     * Noted BEFORE the tool runs, so a crash half-way through still counts.
     *
     * @return the line this action owns, or -1 when no more actions are allowed
     */
    private synchronized int started(String toolName) {
        if (closed) {
            return -1;
        }
        happened.add("\"" + readable(toolName) + "\" was started, but I can't tell if it went through.");
        return happened.size() - 1;
    }

    private synchronized void finished(int line, String toolAnswer) {
        String text = plain(toolAnswer);
        happened.set(line, text.length() > MAX_RESULT_CHARS ? text.substring(0, MAX_RESULT_CHARS) + "…" : text);
    }

    /** "sendTelegramMessage" becomes "send telegram message". */
    private static String readable(String toolName) {
        return toolName.replaceAll("([a-z])([A-Z])", "$1 $2").toLowerCase();
    }

    /** Tools answer with a JSON string ("\"Message sent.\""); people should not see the quotes. */
    private static String plain(String toolAnswer) {
        try {
            return toolAnswer.startsWith("\"") ? JSON.readValue(toolAnswer, String.class) : toolAnswer;
        } catch (JsonProcessingException e) {
            return toolAnswer;
        }
    }

    /** One tool that does something, with a note-taker around it. */
    private final class Watched implements ToolCallback {

        private final ToolCallback tool;

        private Watched(ToolCallback tool) {
            this.tool = tool;
        }

        @Override
        public ToolDefinition getToolDefinition() {
            return tool.getToolDefinition();
        }

        @Override
        public ToolMetadata getToolMetadata() {
            return tool.getToolMetadata();
        }

        @Override
        public String call(String input) {
            return run(() -> tool.call(input));
        }

        @Override
        public String call(String input, ToolContext context) {
            return run(() -> tool.call(input, context));
        }

        private String run(Supplier<String> action) {
            int line = started(getToolDefinition().name());
            if (line < 0) {
                return "\"ERROR: this message has already ended, so nothing was done.\"";
            }
            String answer = action.get(); // if this throws, the "can't tell" line stays
            finished(line, answer == null ? "" : answer);
            return answer;
        }
    }
}
