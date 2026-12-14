package com.jobfinder.engine;

import com.jobfinder.settings.AdminSettingsController;
import com.jobfinder.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Pulizia notturna (alle 3:30): toglie gli annunci che nessun robot ritrova da più di N giorni
 * (Impostazioni, default 90), tranne quelli salvati o con una candidatura, e lo storico delle esecuzioni
 * più vecchio di N giorni.
 * Un annuncio ancora presente sulla fonte viene "rivisto" a ogni esecuzione (last_seen_at) e quindi resta.
 */
@Service
public class AdCleanupService {

    public record CleanupResult(int retentionDays, int adsDeleted, int runsDeleted) {}

    private static final Logger log = LoggerFactory.getLogger(AdCleanupService.class);

    private final JdbcTemplate jdbc;
    private final SettingsService settings;

    public AdCleanupService(JdbcTemplate jdbc, SettingsService settings) {
        this.jdbc = jdbc;
        this.settings = settings;
    }

    @Scheduled(cron = "${app.cleanup.cron:0 30 3 * * *}")
    public void nightly() {
        run();
    }

    @Transactional
    public CleanupResult run() {
        int days = settings.getInt(SettingsService.ADS_RETENTION_DAYS, AdminSettingsController.DEFAULT_RETENTION_DAYS);
        // i collegamenti robot-annuncio spariscono con l'annuncio (ON DELETE CASCADE)
        // si conservano gli annunci salvati o con una candidatura di qualche utente
        int ads = jdbc.update("""
                DELETE FROM job_ads a WHERE a.last_seen_at < NOW() - make_interval(days => ?)
                  AND NOT EXISTS (SELECT 1 FROM user_ad_states st WHERE st.job_ad_id = a.id
                                  AND (st.saved OR st.application_status IS NOT NULL))
                """, days);
        int runs = jdbc.update("""
                DELETE FROM robot_runs WHERE status <> 'RUNNING' AND started_at < NOW() - make_interval(days => ?)
                """, days);
        log.info("Pulizia: {} annunci e {} esecuzioni più vecchi di {} giorni eliminati", ads, runs, days);
        return new CleanupResult(days, ads, runs);
    }
}
