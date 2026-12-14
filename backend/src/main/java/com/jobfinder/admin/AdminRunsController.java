package com.jobfinder.admin;

import com.jobfinder.notification.NotificationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Monitoraggio globale (solo admin): esecuzioni di tutti gli utenti, riepilogo delle ultime 24 ore,
 * robot in errore e stato di ogni fonte.
 */
@RestController
@RequestMapping("/api/admin/runs")
public class AdminRunsController {

    public record RunRow(long id, long robotId, String robotName, String username, String trigger, String status,
                         LocalDateTime startedAt, LocalDateTime finishedAt, int adsFound, int adsNew, String message) {}

    public record SourceHealth(String code, String name, boolean enabled, int runs, int success, int failed, int skipped,
                               int fetched, long avgMs, LocalDateTime lastAt, String lastStatus, String lastMessage) {}

    public record FailingRobot(long robotId, String robotName, String username, boolean active, int failureStreak,
                               String lastMessage) {}

    public record Overview(Map<String, Integer> last24h, int newAds24h, List<RunRow> running, List<RunRow> recent,
                           List<FailingRobot> failingRobots, List<SourceHealth> sources) {}

    private static final String RUN_SELECT = """
            SELECT r.id, r.robot_id, sr.name AS robot_name, u.username, r.trigger_type, r.status,
                   r.started_at, r.finished_at, r.ads_found, r.ads_new, r.message
            FROM robot_runs r JOIN search_robots sr ON sr.id = r.robot_id JOIN users u ON u.id = sr.user_id
            """;

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;

    public AdminRunsController(JdbcTemplate jdbc, NotificationService notifications) {
        this.jdbc = jdbc;
        this.notifications = notifications;
    }

    @GetMapping
    public Overview overview(@RequestParam(required = false) String status,
                             @RequestParam(required = false) String username,
                             @RequestParam(defaultValue = "50") int limit) {
        Map<String, Integer> last24h = new LinkedHashMap<>();
        for (String s : List.of("SUCCESS", "PARTIAL", "FAILED", "SKIPPED", "RUNNING")) last24h.put(s, 0);
        jdbc.query("SELECT status, COUNT(*) AS n FROM robot_runs WHERE started_at > NOW() - INTERVAL '24 hours' GROUP BY status",
                rs -> { last24h.put(rs.getString("status"), rs.getInt("n")); });
        Integer newAds = jdbc.queryForObject(
                "SELECT COALESCE(SUM(ads_new),0) FROM robot_runs WHERE started_at > NOW() - INTERVAL '24 hours'", Integer.class);

        List<RunRow> running = jdbc.query(RUN_SELECT + " WHERE r.status = 'RUNNING' ORDER BY r.started_at", this::run);

        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (status != null && !status.isBlank()) {
            where.append(" AND r.status = ?");
            args.add(status.trim().toUpperCase(Locale.ROOT));
        }
        if (username != null && !username.isBlank()) {
            where.append(" AND u.username = ?");
            args.add(username.trim());
        }
        args.add(Math.max(1, Math.min(limit, 200)));
        List<RunRow> recent = jdbc.query(RUN_SELECT + where + " ORDER BY r.started_at DESC LIMIT ?", this::run, args.toArray());

        return new Overview(last24h, newAds == null ? 0 : newAds, running, recent, failing(), sources());
    }

    /** Robot (di tutti gli utenti) con almeno 2 esecuzioni fallite di fila. */
    private List<FailingRobot> failing() {
        List<FailingRobot> out = new ArrayList<>();
        jdbc.query("""
                SELECT sr.id, sr.name, sr.active, u.username,
                       (SELECT message FROM robot_runs WHERE robot_id = sr.id AND status = 'FAILED'
                        ORDER BY started_at DESC LIMIT 1) AS last_message
                FROM search_robots sr JOIN users u ON u.id = sr.user_id
                WHERE EXISTS (SELECT 1 FROM robot_runs WHERE robot_id = sr.id AND status = 'FAILED')
                """, rs -> {
            long id = rs.getLong("id");
            int streak = notifications.failureStreak(id);
            if (streak >= 2) {
                out.add(new FailingRobot(id, rs.getString("name"), rs.getString("username"), rs.getBoolean("active"),
                        streak, rs.getString("last_message")));
            }
        });
        out.sort(Comparator.comparingInt(FailingRobot::failureStreak).reversed());
        return out;
    }

    /** Stato delle fonti negli ultimi 7 giorni, con l'ultimo esito (i siti monitorati sono registrati come SITES). */
    private List<SourceHealth> sources() {
        return jdbc.query("""
                SELECT js.code, js.name, js.enabled,
                       COUNT(s.id) AS runs,
                       COUNT(s.id) FILTER (WHERE s.status = 'SUCCESS') AS success,
                       COUNT(s.id) FILTER (WHERE s.status = 'FAILED') AS failed,
                       COUNT(s.id) FILTER (WHERE s.status = 'SKIPPED') AS skipped,
                       COALESCE(SUM(s.fetched), 0) AS fetched,
                       COALESCE(AVG(s.duration_ms) FILTER (WHERE s.status <> 'SKIPPED'), 0) AS avg_ms,
                       last.started_at AS last_at, last.status AS last_status, last.message AS last_message
                FROM job_sources js
                LEFT JOIN robot_run_sources s ON s.source_code = CASE WHEN js.code = 'SITE' THEN 'SITES' ELSE js.code END
                     AND s.run_id IN (SELECT id FROM robot_runs WHERE started_at > NOW() - INTERVAL '7 days')
                LEFT JOIN LATERAL (
                    SELECT r.started_at, s2.status, s2.message FROM robot_run_sources s2 JOIN robot_runs r ON r.id = s2.run_id
                    WHERE s2.source_code = CASE WHEN js.code = 'SITE' THEN 'SITES' ELSE js.code END ORDER BY r.started_at DESC LIMIT 1) last ON TRUE
                GROUP BY js.code, js.name, js.enabled, last.started_at, last.status, last.message
                ORDER BY js.enabled DESC, js.name
                """, (rs, i) -> new SourceHealth(rs.getString("code"), rs.getString("name"), rs.getBoolean("enabled"),
                rs.getInt("runs"), rs.getInt("success"), rs.getInt("failed"), rs.getInt("skipped"),
                rs.getInt("fetched"), Math.round(rs.getDouble("avg_ms")), ts(rs.getTimestamp("last_at")),
                rs.getString("last_status"), rs.getString("last_message")));
    }

    private RunRow run(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new RunRow(rs.getLong("id"), rs.getLong("robot_id"), rs.getString("robot_name"), rs.getString("username"),
                rs.getString("trigger_type"), rs.getString("status"), ts(rs.getTimestamp("started_at")),
                ts(rs.getTimestamp("finished_at")), rs.getInt("ads_found"), rs.getInt("ads_new"), rs.getString("message"));
    }

    private static LocalDateTime ts(Timestamp t) {
        return t == null ? null : t.toLocalDateTime();
    }
}
