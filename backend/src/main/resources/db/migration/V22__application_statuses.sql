-- Fase 9: stati della candidatura estesi (Colloquio HR, Colloquio tecnico, Nessuna risposta).
-- Gli stati esistenti restano validi; "INTERVIEW" diventa "INTERVIEW_HR". La data dell'ultimo cambio non si tocca,
-- così il calcolo delle schede ferme (Fase 10) parte dal giorno in cui lo stato è stato davvero impostato.
UPDATE user_ad_states SET application_status = 'INTERVIEW_HR' WHERE application_status = 'INTERVIEW';
