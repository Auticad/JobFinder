-- Impostazioni generali modificabili dall'admin (chiavi API, pulizia, ...).
-- I valori segreti sono cifrati dall'applicazione (AES-GCM) prima di arrivare qui.
CREATE TABLE app_settings (
    key         VARCHAR(100)  PRIMARY KEY,
    value       TEXT,
    secret      BOOLEAN       NOT NULL DEFAULT FALSE,
    updated_at  TIMESTAMP     NOT NULL DEFAULT NOW(),
    updated_by  VARCHAR(50)
);

-- Doppioni tra fonti diverse: stesso titolo + azienda (o località) normalizzati.
ALTER TABLE job_ads ADD COLUMN dedup_key VARCHAR(600);
CREATE INDEX idx_job_ads_dedup ON job_ads(dedup_key);
CREATE INDEX idx_job_ads_last_seen ON job_ads(last_seen_at);

-- Le esecuzioni programmate cercano i robot attivi da eseguire
CREATE INDEX idx_search_robots_due ON search_robots(active, last_run_at);

-- Fonte degli annunci letti dai "Siti da monitorare" con il lettore generico (JobPosting / RSS).
-- site_reader = non si sceglie con una casella nel robot: si usa aggiungendo siti al robot.
ALTER TABLE job_sources ADD COLUMN site_reader BOOLEAN NOT NULL DEFAULT FALSE;
INSERT INTO job_sources (code, name, description, requires_key, enabled, site_reader, sort_order) VALUES
 ('SITE', 'Siti monitorati', 'Annunci letti dai siti da monitorare (dati JobPosting o feed RSS)', FALSE, TRUE, TRUE, 90);
