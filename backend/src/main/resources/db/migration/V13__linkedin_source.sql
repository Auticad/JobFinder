-- LinkedIn: offerte pubbliche, cercate con parole chiave e zona del robot (il robots.txt del sito vieta l'accesso automatico senza permesso).
-- Parte spenta: si accende da Impostazioni → Fonti.
INSERT INTO job_sources (code, name, description, requires_key, enabled, site_reader, sort_order) VALUES
 ('LINKEDIN', 'LinkedIn', 'Offerte pubbliche di LinkedIn, cercate con parole chiave e zona del robot', FALSE, FALSE, FALSE, 6);
