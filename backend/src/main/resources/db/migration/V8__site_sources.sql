-- Fonti che non si scelgono nel robot ma arrivano dai "Siti da monitorare" (es. Subito.it).
-- Servono come fonte degli annunci salvati e nel filtro "Fonte" della ricerca.
ALTER TABLE job_sources ADD COLUMN site_only BOOLEAN NOT NULL DEFAULT FALSE;

INSERT INTO job_sources (code, name, description, requires_key, enabled, site_only, sort_order) VALUES
 ('SUBITO', 'Subito.it', 'Letto dai siti da monitorare (ricerche nella categoria Lavoro)', FALSE, TRUE, TRUE, 10);
