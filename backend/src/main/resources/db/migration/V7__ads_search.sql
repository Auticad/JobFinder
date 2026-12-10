-- Ricerca testuale sugli annunci: titolo (peso A), azienda (B), estratto della descrizione (C).
-- Configurazione 'simple' (senza stemming) perché gli annunci sono in più lingue.
ALTER TABLE job_ads ADD COLUMN search_vector tsvector GENERATED ALWAYS AS (
    setweight(to_tsvector('simple', coalesce(title, '')), 'A') ||
    setweight(to_tsvector('simple', coalesce(company, '')), 'B') ||
    setweight(to_tsvector('simple', coalesce(location, '')), 'B') ||
    setweight(to_tsvector('simple', coalesce(description_excerpt, '')), 'C')
) STORED;

CREATE INDEX idx_job_ads_search ON job_ads USING GIN (search_vector);
CREATE INDEX idx_robot_job_ads_ad ON robot_job_ads(job_ad_id);
