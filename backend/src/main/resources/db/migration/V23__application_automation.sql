-- Fase 10: automazioni delle candidature. Nessuna scheda si sposta o si cancella da sola: il portale avvisa e l'utente decide.
-- interview_at:          data e ora del colloquio, nell'ora del portale
-- interview_reminded_at: quando è partito il promemoria per questa data (si azzera se la data cambia)
-- review_at:             ultima volta che l'utente ha confermato «ancora in corso» su una scheda ferma
-- stalled_notified_at:   quando è partito l'avviso «senza novità» (si azzera con un nuovo stato o con «ancora in corso»)
ALTER TABLE user_ad_states ADD COLUMN interview_at          TIMESTAMP;
ALTER TABLE user_ad_states ADD COLUMN interview_reminded_at TIMESTAMP;
ALTER TABLE user_ad_states ADD COLUMN review_at             TIMESTAMP;
ALTER TABLE user_ad_states ADD COLUMN stalled_notified_at   TIMESTAMP;

-- stalled_days: giorni senza novità dopo i quali una candidatura aperta è «ferma» (0 = avviso spento)
-- email_reminders: i promemoria (colloquio, schede ferme) arrivano anche per email
ALTER TABLE user_notification_settings ADD COLUMN stalled_days     SMALLINT NOT NULL DEFAULT 30 CHECK (stalled_days BETWEEN 0 AND 365);
ALTER TABLE user_notification_settings ADD COLUMN email_reminders  BOOLEAN  NOT NULL DEFAULT TRUE;

-- Lettere: oltre alla lettera di presentazione, il messaggio di sollecito e quello di ringraziamento dopo il colloquio
ALTER TABLE generated_letters ADD COLUMN kind VARCHAR(12) NOT NULL DEFAULT 'COVER' CHECK (kind IN ('COVER', 'FOLLOW_UP', 'THANK_YOU'));
