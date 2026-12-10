-- Subito.it si sceglie nel robot con la sua casella, come le altre fonti.
-- (job_sources.enabled resta l'interruttore generale della fonte, per tutti i robot)
-- Resta spenta: la accende l'amministratore da Impostazioni -> Fonti, solo se il sito lo permette.
UPDATE job_sources SET enabled = FALSE WHERE code = 'SUBITO';
