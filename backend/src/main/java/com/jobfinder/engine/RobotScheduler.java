package com.jobfinder.engine;

import com.jobfinder.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Esecuzioni automatiche: ogni minuto avvia i robot attivi la cui ultima esecuzione è più vecchia della
 * frequenza scelta (ogni ora, 6 ore, 12 ore, una volta al giorno). Al massimo {@value #MAX_PER_TICK} robot
 * per giro, i più "in ritardo" prima, così il carico sulle fonti resta distribuito.
 * Si spegne dalle Impostazioni (scheduler.enabled).
 */
@Component
public class RobotScheduler {

    static final int MAX_PER_TICK = 5;
    private static final Logger log = LoggerFactory.getLogger(RobotScheduler.class);

    private final JdbcTemplate jdbc;
    private final RobotRunService runService;
    private final SettingsService settings;

    public RobotScheduler(JdbcTemplate jdbc, RobotRunService runService, SettingsService settings) {
        this.jdbc = jdbc;
        this.runService = runService;
        this.settings = settings;
    }

    @Scheduled(initialDelayString = "${app.scheduler.initial-delay-ms:60000}", fixedDelayString = "${app.scheduler.tick-ms:60000}")
    public void tick() {
        if (!settings.getBoolean(SettingsService.SCHEDULER_ENABLED, true)) return;
        List<Long> due = jdbc.queryForList("""
                SELECT r.id
                FROM search_robots r
                JOIN users u ON u.id = r.user_id
                WHERE r.active AND u.enabled
                  AND (r.last_run_at IS NULL OR r.last_run_at < NOW() - make_interval(hours =>
                        CASE r.frequency WHEN 'HOURLY' THEN 1 WHEN 'EVERY_6_HOURS' THEN 6
                                         WHEN 'EVERY_12_HOURS' THEN 12 ELSE 24 END))
                  AND NOT EXISTS (SELECT 1 FROM robot_runs x WHERE x.robot_id = r.id AND x.status = 'RUNNING')
                ORDER BY r.last_run_at NULLS FIRST
                LIMIT ?
                """, Long.class, MAX_PER_TICK);
        for (Long robotId : due) {
            if (runService.startScheduled(robotId)) log.info("Esecuzione programmata avviata per il robot {}", robotId);
        }
    }
}
