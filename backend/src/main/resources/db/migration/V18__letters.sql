-- Fase 4: lettere di presentazione.
-- La lettera sopravvive alla pulizia degli annunci vecchi: del suo annuncio si conservano titolo, azienda e indirizzo.
ALTER TABLE generated_letters ALTER COLUMN job_ad_id DROP NOT NULL;
ALTER TABLE generated_letters DROP CONSTRAINT generated_letters_job_ad_id_fkey;
ALTER TABLE generated_letters ADD CONSTRAINT generated_letters_job_ad_id_fkey
    FOREIGN KEY (job_ad_id) REFERENCES job_ads(id) ON DELETE SET NULL;

ALTER TABLE generated_letters ADD COLUMN ad_title   VARCHAR(500);
ALTER TABLE generated_letters ADD COLUMN ad_company VARCHAR(255);
ALTER TABLE generated_letters ADD COLUMN ad_url     VARCHAR(1000);
ALTER TABLE generated_letters ADD COLUMN language   VARCHAR(5)  NOT NULL DEFAULT 'it';
ALTER TABLE generated_letters ADD COLUMN tone       VARCHAR(20) NOT NULL DEFAULT 'FORMAL';
ALTER TABLE generated_letters ADD COLUMN edited     BOOLEAN     NOT NULL DEFAULT FALSE;
ALTER TABLE generated_letters ADD COLUMN updated_at TIMESTAMP   NOT NULL DEFAULT NOW();

CREATE INDEX idx_generated_letters_ad ON generated_letters(user_id, job_ad_id);
