package com.sahayak.admin;

import com.sahayak.monitoring.ProviderHealthService;
import com.sahayak.usage.UsageService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.List;

/**
 * Aggregate numbers for the owner's dashboard: how much the server is used,
 * what's failing, and how close people are to the daily allowance.
 *
 * Every query here counts rows. None of them select message text, note text or
 * activity descriptions — the point is to answer "is it working and is it
 * growing" without reading anybody's conversations, which is what the published
 * privacy page promises.
 */
@Service
public class AdminStatsService {

    private static final Logger log = LoggerFactory.getLogger(AdminStatsService.class);
    private static final int WINDOW_DAYS = 14;

    /** One row of the activity chart. */
    public record DayStat(String day, long messages, long activeUsers, long signups) {
    }

    public record EngineStat(String id, String label, String model, String status,
                             long requests, long failures, long avgMillis, String lastError) {
    }

    public record FeatureStat(String kind, long count) {
    }

    public record Totals(long users, long usersActiveToday, long usersActive7d, long signupsToday,
                         long messagesToday, long messages7d, long conversations,
                         long tasksPending, long tasksFailed, long connections, long usersWithOwnKey) {
    }

    public record CapStat(boolean enabled, int cap, long atLimitToday, long nearLimitToday,
                          long spendingToday, long poolMessagesToday) {
    }

    public record Dashboard(Totals totals, List<DayStat> days, List<EngineStat> engines,
                            List<FeatureStat> features, CapStat cap, String enginesNote) {
    }

    private final JdbcTemplate jdbc;
    private final ProviderHealthService health;
    private final UsageService usage;
    private final com.sahayak.agent.ChatClientFactory factory;
    private final com.sahayak.agent.AiModelRegistry registry;

    public AdminStatsService(JdbcTemplate jdbc, ProviderHealthService health, UsageService usage,
                             com.sahayak.agent.ChatClientFactory factory,
                             com.sahayak.agent.AiModelRegistry registry) {
        this.jdbc = jdbc;
        this.health = health;
        this.usage = usage;
        this.factory = factory;
        this.registry = registry;
    }

    public Dashboard dashboard() {
        return new Dashboard(totals(), days(), engines(), features(), cap(),
                "Counted since the server last restarted — these reset on every deploy.");
    }

    /**
     * Messages live in Spring AI's memory table, which only knows a conversation
     * id string; conversations knows the user. Same join the user list uses.
     */
    private static final String MESSAGE_JOIN = """
            FROM spring_ai_chat_memory m
            JOIN conversations c
              ON m.conversation_id = CONCAT('u', CAST(c.user_id AS text), ':c', CAST(c.id AS text))
            WHERE m.type = 'USER'
            """;

    private Totals totals() {
        return new Totals(
                count("SELECT COUNT(*) FROM users"),
                count("SELECT COUNT(DISTINCT id) FROM users WHERE last_seen_at >= CURRENT_DATE"),
                count("SELECT COUNT(DISTINCT id) FROM users WHERE last_seen_at >= CURRENT_DATE - 6"),
                count("SELECT COUNT(*) FROM users WHERE created_at >= CURRENT_DATE"),
                count("SELECT COUNT(*) " + MESSAGE_JOIN + " AND m.\"timestamp\" >= CURRENT_DATE"),
                count("SELECT COUNT(*) " + MESSAGE_JOIN + " AND m.\"timestamp\" >= CURRENT_DATE - 6"),
                count("SELECT COUNT(*) FROM conversations"),
                count("SELECT COUNT(*) FROM scheduled_tasks WHERE status = 'PENDING'"),
                count("SELECT COUNT(*) FROM scheduled_tasks WHERE status = 'FAILED'"),
                count("SELECT COUNT(*) FROM connections"),
                count("SELECT COUNT(DISTINCT user_id) FROM user_ai_keys"));
    }

    /** The last fortnight, newest first — the shape of growth at a glance. */
    private List<DayStat> days() {
        List<DayStat> out = new ArrayList<>();
        try {
            jdbc.query("""
                    WITH span AS (
                      SELECT generate_series(CURRENT_DATE - ?::int, CURRENT_DATE, '1 day')::date AS day
                    ),
                    msgs AS (
                      SELECT m."timestamp"::date AS day, COUNT(*) AS n, COUNT(DISTINCT c.user_id) AS users
                      """ + MESSAGE_JOIN + """
                      GROUP BY 1
                    ),
                    joined AS (
                      SELECT created_at::date AS day, COUNT(*) AS n FROM users GROUP BY 1
                    )
                    SELECT span.day,
                           COALESCE(msgs.n, 0),
                           COALESCE(msgs.users, 0),
                           COALESCE(joined.n, 0)
                    FROM span
                    LEFT JOIN msgs ON msgs.day = span.day
                    LEFT JOIN joined ON joined.day = span.day
                    ORDER BY span.day DESC
                    """,
                    rs -> {
                        out.add(new DayStat(rs.getString(1), rs.getLong(2), rs.getLong(3), rs.getLong(4)));
                    },
                    WINDOW_DAYS - 1);
        } catch (Exception e) {
            log.warn("Daily stats unavailable: {}", e.getMessage());
        }
        return out;
    }

    /**
     * The SERVER's own engines. Every configured one is listed even at zero
     * calls — "Mistral isn't here" is ambiguous between not-configured and
     * not-used-yet, and the owner needs to tell those apart. Scopes containing
     * ":u" are users' own keys: their quota, their business, not this dashboard.
     */
    private List<EngineStat> engines() {
        var snapshots = health.snapshot();
        var seen = new java.util.LinkedHashSet<String>();
        registry.options().forEach(o -> seen.add(o.id()));
        snapshots.keySet().stream().filter(k -> !k.contains(":u")).sorted().forEach(seen::add);

        List<EngineStat> out = new ArrayList<>();
        for (String scope : seen) {
            var s = snapshots.get(scope);
            out.add(new EngineStat(scope, labelFor(scope), modelFor(scope),
                    ProviderHealthService.statusOf(s),
                    s == null ? 0 : s.totalRequests(),
                    s == null ? 0 : s.totalFailures(),
                    s == null ? 0 : s.avgMillis(),
                    s == null || s.lastError() == null ? null : s.lastError().message()));
        }
        return out;
    }

    /** Router lanes aren't real engine ids, so they need their own names. */
    private String labelFor(String scope) {
        return switch (scope) {
            case "local" -> "Local brain (free)";
            case "groq:light" -> "Quick lane";
            default -> factory.known(scope) ? factory.labelOf(scope) : scope;
        };
    }

    private String modelFor(String scope) {
        return factory.known(scope) ? factory.modelOf(scope) : "";
    }

    /** Which abilities people actually use — the KIND only, never the description. */
    private List<FeatureStat> features() {
        List<FeatureStat> out = new ArrayList<>();
        try {
            jdbc.query("""
                    SELECT kind, COUNT(*) FROM activity_events
                    WHERE created_at >= CURRENT_DATE - 29
                    GROUP BY kind ORDER BY 2 DESC LIMIT 12
                    """,
                    rs -> {
                        out.add(new FeatureStat(rs.getString(1), rs.getLong(2)));
                    });
        } catch (Exception e) {
            log.warn("Feature stats unavailable: {}", e.getMessage());
        }
        return out;
    }

    /** How much pressure the shared pool is under — the BYOK conversion signal. */
    private CapStat cap() {
        if (!usage.enabled()) {
            return new CapStat(false, 0, 0, 0, 0, 0);
        }
        int limit = usage.cap();
        return new CapStat(true, limit,
                count("SELECT COUNT(*) FROM daily_usage WHERE day = CURRENT_DATE AND used >= " + limit),
                count("SELECT COUNT(*) FROM daily_usage WHERE day = CURRENT_DATE AND used >= " + (limit * 4 / 5)
                        + " AND used < " + limit),
                count("SELECT COUNT(*) FROM daily_usage WHERE day = CURRENT_DATE AND used > 0"),
                count("SELECT COALESCE(SUM(used), 0) FROM daily_usage WHERE day = CURRENT_DATE"));
    }

    private long count(String sql) {
        try {
            Long value = jdbc.queryForObject(sql, Long.class);
            return value == null ? 0 : value;
        } catch (Exception e) {
            log.warn("Stat query failed ({}): {}", sql, e.getMessage());
            return 0;
        }
    }
}
