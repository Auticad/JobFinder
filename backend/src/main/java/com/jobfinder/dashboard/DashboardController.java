package com.jobfinder.dashboard;

import com.jobfinder.ads.AdDtos.AdCounts;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.notification.NotificationService;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/** Panoramica dell'utente: robot, annunci, candidature, andamento degli ultimi giorni ed esecuzioni recenti. */
@RestController
@RequestMapping("/api/dashboard")
public class DashboardController {

    static final int DAYS = 14;

    public record DayCount(LocalDate date, long count) {}

    public record SourceCount(String code, String name, long count) {}

    public record RunItem(long id, long robotId, String robotName, String status, LocalDateTime startedAt, int adsNew,
                          String message) {}

    public record FailingRobot(long id, String name, int failures) {}

    public record Dashboard(int robotsTotal, int robotsActive, long foundToday, AdCounts ads,
                            Map<String, Long> applications, List<DayCount> perDay, List<SourceCount> bySource,
                            List<RunItem> recentRuns, List<FailingRobot> failingRobots) {}

    private final JdbcTemplate jdbc;
    private final AdSearchService ads;
    private final NotificationService notifications;

    public DashboardController(JdbcTemplate jdbc, AdSearchService ads, NotificationService notifications) {
        this.jdbc = jdbc;
        this.ads = ads;
        this.notifications = notifications;
    }

    @GetMapping
    public Dashboard get(Authentication auth) {
        String username = auth.getName();
        long userId = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);

        Map<String, Object> robots = jdbc.queryForMap(
                "SELECT COUNT(*) AS total, COUNT(*) FILTER (WHERE active) AS active FROM search_robots WHERE user_id = ?", userId);

        // primo ritrovamento di ogni annuncio da parte dei robot dell'utente (scartati esclusi)
        String firstFound = """
                SELECT l.job_ad_id, MIN(l.found_at) AS first_found, MIN(a.source_code) AS source_code
                FROM robot_job_ads l JOIN search_robots r ON r.id = l.robot_id JOIN job_ads a ON a.id = l.job_ad_id
                LEFT JOIN user_ad_states st ON st.user_id = r.user_id AND st.job_ad_id = l.job_ad_id
                WHERE r.user_id = ? AND NOT COALESCE(st.dismissed, FALSE)
                GROUP BY l.job_ad_id
                """;

        Long today = jdbc.queryForObject("SELECT COUNT(*) FROM (" + firstFound + ") f WHERE f.first_found >= CURRENT_DATE",
                Long.class, userId);

        Map<LocalDate, Long> counts = new HashMap<>();
        jdbc.query("SELECT f.first_found::date AS d, COUNT(*) AS n FROM (" + firstFound + ") f "
                        + "WHERE f.first_found >= CURRENT_DATE - ? GROUP BY 1",
                rs -> { counts.put(rs.getDate("d").toLocalDate(), rs.getLong("n")); }, userId, DAYS - 1);
        LocalDate start = jdbc.queryForObject("SELECT CURRENT_DATE", LocalDate.class).minusDays(DAYS - 1);
        List<DayCount> perDay = new ArrayList<>();
        for (int i = 0; i < DAYS; i++) {
            LocalDate d = start.plusDays(i);
            perDay.add(new DayCount(d, counts.getOrDefault(d, 0L)));
        }

        List<SourceCount> bySource = jdbc.query("""
                SELECT s.code, s.name, COUNT(*) AS n FROM (%s) f JOIN job_sources s ON s.code = f.source_code
                WHERE f.first_found >= NOW() - INTERVAL '30 days' GROUP BY s.code, s.name ORDER BY n DESC
                """.formatted(firstFound),
                (rs, i) -> new SourceCount(rs.getString("code"), rs.getString("name"), rs.getLong("n")), userId);

        Map<String, Long> applications = new LinkedHashMap<>();
        for (String s : List.of("APPLIED", "INTERVIEW", "OFFER", "REJECTED")) applications.put(s, 0L);
        jdbc.query("""
                SELECT application_status, COUNT(*) AS n FROM user_ad_states
                WHERE user_id = ? AND application_status IS NOT NULL GROUP BY 1
                """, rs -> { applications.put(rs.getString(1), rs.getLong(2)); }, userId);

        List<RunItem> runs = jdbc.query("""
                SELECT rr.id, rr.robot_id, r.name, rr.status, rr.started_at, rr.ads_new, rr.message
                FROM robot_runs rr JOIN search_robots r ON r.id = rr.robot_id
                WHERE r.user_id = ? ORDER BY rr.started_at DESC LIMIT 8
                """, (rs, i) -> new RunItem(rs.getLong("id"), rs.getLong("robot_id"), rs.getString("name"),
                rs.getString("status"), rs.getTimestamp("started_at").toLocalDateTime(), rs.getInt("ads_new"),
                rs.getString("message")), userId);

        List<FailingRobot> failing = new ArrayList<>();
        jdbc.query("SELECT id, name FROM search_robots WHERE user_id = ? ORDER BY name", rs -> {
            long id = rs.getLong("id");
            int streak = notifications.failureStreak(id);
            if (streak > 0) failing.add(new FailingRobot(id, rs.getString("name"), streak));
        }, userId);

        return new Dashboard(((Number) robots.get("total")).intValue(), ((Number) robots.get("active")).intValue(),
                today == null ? 0 : today, ads.counts(username), applications, perDay, bySource, runs, failing);
    }
}
