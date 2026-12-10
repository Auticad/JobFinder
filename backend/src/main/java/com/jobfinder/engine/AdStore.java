package com.jobfinder.engine;

import com.jobfinder.engine.connector.FetchedAd;
import com.jobfinder.engine.connector.TextUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

/** Salvataggio degli annunci e del collegamento robot-annuncio (SQL diretto per usare ON CONFLICT). */
@Repository
public class AdStore {

    /** Estratto mostrato negli elenchi. */
    public static final int EXCERPT_CHARS = 1500;
    /** Descrizione completa, usata da valutazione e lettere (limite prudenziale: oltre non serve al modello). */
    public static final int FULL_DESCRIPTION_CHARS = 20_000;

    private final JdbcTemplate jdbc;

    public AdStore(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Inserisce o aggiorna l'annuncio e ne restituisce l'id. */
    public long upsert(String sourceCode, FetchedAd ad) {
        return jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt,
                                     description_full, remote, salary_text, contract_text, published_at, dedup_key)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (source_code, external_id) DO UPDATE SET
                    url = EXCLUDED.url, title = EXCLUDED.title, company = EXCLUDED.company,
                    location = EXCLUDED.location, description_excerpt = EXCLUDED.description_excerpt,
                    description_full = EXCLUDED.description_full, remote = EXCLUDED.remote, salary_text = EXCLUDED.salary_text,
                    contract_text = EXCLUDED.contract_text, published_at = EXCLUDED.published_at,
                    dedup_key = EXCLUDED.dedup_key, last_seen_at = NOW()
                RETURNING id
                """, Long.class,
                sourceCode,
                TextUtils.truncate(ad.externalId(), 255),
                TextUtils.truncate(ad.url(), 1000),
                TextUtils.truncate(ad.title(), 500),
                TextUtils.truncate(ad.company(), 255),
                TextUtils.truncate(ad.location(), 255),
                TextUtils.excerpt(ad.descriptionText(), EXCERPT_CHARS),
                TextUtils.truncate(ad.descriptionText(), FULL_DESCRIPTION_CHARS),
                ad.remote(),
                TextUtils.truncate(ad.salaryText(), 255),
                TextUtils.truncate(ad.contractText(), 255),
                ad.publishedAt(),
                dedupKey(ad));
    }

    /**
     * Chiave per riconoscere lo stesso annuncio pubblicato su fonti diverse: titolo + azienda + prima parola
     * della località, normalizzati. Senza azienda né località l'annuncio non viene confrontato (null).
     */
    static String dedupKey(FetchedAd ad) {
        String company = clean(ad.company());
        String city = clean(ad.location());
        int space = city.indexOf(' ');
        if (space > 0) city = city.substring(0, space);
        if (company.isEmpty() && city.isEmpty()) return null;
        String title = clean(ad.title());
        if (title.isEmpty()) return null;
        return TextUtils.truncate(title + "|" + company + "|" + city, 600);
    }

    private static String clean(String s) {
        return TextUtils.normalize(s).replaceAll("[^a-z0-9]+", " ").trim();
    }

    /** Collega l'annuncio al robot; restituisce true se il robot non l'aveva mai trovato prima. */
    /**
     * Collega l'annuncio al robot. Restituisce false se era già collegato oppure se il robot ha già lo stesso
     * annuncio preso da un'altra fonte (stessa dedup_key): così non compare due volte.
     */
    public boolean linkToRobot(long robotId, long adId, long runId) {
        return jdbc.update("""
                INSERT INTO robot_job_ads (robot_id, job_ad_id, run_id)
                SELECT ?, ?, ?
                WHERE NOT EXISTS (
                    SELECT 1 FROM robot_job_ads l JOIN job_ads a ON a.id = l.job_ad_id
                    WHERE l.robot_id = ? AND a.id <> ?
                      AND a.dedup_key = (SELECT dedup_key FROM job_ads WHERE id = ?))
                ON CONFLICT (robot_id, job_ad_id) DO NOTHING
                """, robotId, adId, runId, robotId, adId, adId) == 1;
    }

    /** Registra l'esito dell'ultima lettura di un sito da monitorare. */
    public void markSite(long siteId, boolean ok, String error) {
        jdbc.update("UPDATE robot_sites SET last_status = ?, last_error = ?, last_checked_at = NOW() WHERE id = ?",
                ok ? "OK" : "ERROR", error, siteId);
    }

    public void touchRobotLastRun(long robotId) {
        jdbc.update("UPDATE search_robots SET last_run_at = NOW() WHERE id = ?", robotId);
    }
}
