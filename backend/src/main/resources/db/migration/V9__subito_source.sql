-- Subito.it diventa una fonte selezionabile come le altre: il robot costruisce la ricerca
-- (parole chiave in "q", regione e provincia nel percorso). Parte spenta: si attiva quando serve.
ALTER TABLE job_sources DROP COLUMN site_only;

UPDATE job_sources
   SET enabled = FALSE,
       sort_order = 5,
       description = 'Annunci italiani di Subito.it (categoria Lavoro), cercati con parole chiave e zona del robot'
 WHERE code = 'SUBITO';
