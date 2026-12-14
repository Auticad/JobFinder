package com.jobfinder.engine;

import com.jobfinder.common.ApiException;
import com.jobfinder.engine.RunDtos.AdResponse;
import com.jobfinder.engine.RunDtos.RunResponse;
import com.jobfinder.engine.RunDtos.RunSummary;
import com.jobfinder.robot.SearchRobotRepository;
import com.jobfinder.user.UserRepository;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.*;

@Service
public class RobotRunService {

    private final RobotRunRepository runs;
    private final SearchRobotRepository robots;
    private final UserRepository users;
    private final RobotRunExecutor executor;
    private final NamedParameterJdbcTemplate jdbc;

    public RobotRunService(RobotRunRepository runs, SearchRobotRepository robots, UserRepository users,
                           RobotRunExecutor executor, NamedParameterJdbcTemplate jdbc) {
        this.runs = runs;
        this.robots = robots;
        this.users = users;
        this.executor = executor;
        this.jdbc = jdbc;
    }

    /** All'avvio: le esecuzioni rimaste "in corso" da un arresto precedente vengono chiuse come fallite. */
    @EventListener(ApplicationReadyEvent.class)
    public void cleanupInterruptedRuns() {
        runs.failInterruptedRuns();
    }

    /** Avvia subito un'esecuzione manuale; il lavoro prosegue in background. */
    public RunResponse startManual(String username, long robotId) {
        checkOwner(username, robotId);
        RobotRun run;
        try {
            run = runs.saveAndFlush(new RobotRun(robotId, RunTrigger.MANUAL));
        } catch (DataIntegrityViolationException e) {
            throw new ApiException(HttpStatus.CONFLICT, "Il robot è già in esecuzione");
        }
        executor.execute(run.getId());
        return RunResponse.from(run);
    }

    /** Avvia un'esecuzione programmata; false se il robot è già in esecuzione. */
    public boolean startScheduled(long robotId) {
        RobotRun run;
        try {
            run = runs.saveAndFlush(new RobotRun(robotId, RunTrigger.SCHEDULED));
        } catch (DataIntegrityViolationException e) {
            return false;
        }
        executor.execute(run.getId());
        return true;
    }

    @Transactional(readOnly = true)
    public List<RunResponse> list(String username, long robotId) {
        checkOwner(username, robotId);
        return runs.findTop20ByRobotIdOrderByStartedAtDesc(robotId).stream().map(RunResponse::from).toList();
    }

    @Transactional(readOnly = true)
    public RunResponse get(String username, long robotId, long runId) {
        checkOwner(username, robotId);
        return runs.findByIdAndRobotId(runId, robotId).map(RunResponse::from)
                .orElseThrow(() -> ApiException.notFound("Esecuzione non trovata"));
    }

    /** Ultimi annunci trovati dal robot (senza gli scartati); "nuovo" = non ancora visto dal proprietario. */
    public List<AdResponse> latestAds(String username, long robotId, int limit) {
        checkOwner(username, robotId);
        int safeLimit = Math.max(1, Math.min(limit, 200));
        return jdbc.query("""
                SELECT a.id, a.source_code, s.name AS source_name, a.title, a.company, a.location,
                       a.description_excerpt, a.remote, a.salary_text, a.contract_text, a.url,
                       a.published_at, l.found_at, st.seen_at IS NULL AS is_new
                FROM robot_job_ads l
                JOIN search_robots r ON r.id = l.robot_id
                JOIN job_ads a ON a.id = l.job_ad_id
                JOIN job_sources s ON s.code = a.source_code
                LEFT JOIN user_ad_states st ON st.job_ad_id = a.id AND st.user_id = r.user_id
                WHERE l.robot_id = :robotId AND NOT COALESCE(st.dismissed, FALSE)
                ORDER BY COALESCE(a.published_at, l.found_at) DESC
                LIMIT :limit
                """, new MapSqlParameterSource().addValue("robotId", robotId).addValue("limit", safeLimit),
                (rs, i) -> new AdResponse(rs.getLong("id"), rs.getString("source_code"), rs.getString("source_name"),
                        rs.getString("title"), rs.getString("company"), rs.getString("location"),
                        rs.getString("description_excerpt"), rs.getBoolean("remote"), rs.getString("salary_text"),
                        rs.getString("contract_text"), rs.getString("url"), toLdt(rs.getTimestamp("published_at")),
                        toLdt(rs.getTimestamp("found_at")), rs.getBoolean("is_new")));
    }

    /** Numero di annunci per robot. */
    public Map<Long, Long> adsCount(Collection<Long> robotIds) {
        if (robotIds.isEmpty()) return Map.of();
        Map<Long, Long> out = new HashMap<>();
        // gli annunci scartati dal proprietario del robot non si contano
        jdbc.query("""
                SELECT l.robot_id, COUNT(*) AS n
                FROM robot_job_ads l
                JOIN search_robots r ON r.id = l.robot_id
                LEFT JOIN user_ad_states st ON st.job_ad_id = l.job_ad_id AND st.user_id = r.user_id
                WHERE l.robot_id IN (:ids) AND NOT COALESCE(st.dismissed, FALSE)
                GROUP BY l.robot_id
                """,
                Map.of("ids", robotIds), rs -> { out.put(rs.getLong("robot_id"), rs.getLong("n")); });
        return out;
    }

    /** Ultima esecuzione di ogni robot. */
    public Map<Long, RunSummary> lastRuns(Collection<Long> robotIds) {
        if (robotIds.isEmpty()) return Map.of();
        Map<Long, RunSummary> out = new HashMap<>();
        jdbc.query("""
                SELECT DISTINCT ON (robot_id) robot_id, id, status, started_at, finished_at, ads_new
                FROM robot_runs WHERE robot_id IN (:ids) ORDER BY robot_id, started_at DESC
                """, Map.of("ids", robotIds), rs -> {
            out.put(rs.getLong("robot_id"), new RunSummary(rs.getLong("id"), RunStatus.valueOf(rs.getString("status")),
                    toLdt(rs.getTimestamp("started_at")), toLdt(rs.getTimestamp("finished_at")), rs.getInt("ads_new")));
        });
        return out;
    }

    private void checkOwner(String username, long robotId) {
        long userId = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
        if (!robots.existsByIdAndUserId(robotId, userId)) throw ApiException.notFound("Robot non trovato");
    }

    private static LocalDateTime toLdt(Timestamp t) {
        return t == null ? null : t.toLocalDateTime();
    }
}
