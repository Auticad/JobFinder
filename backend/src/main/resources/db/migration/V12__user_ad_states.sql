-- Stato personale di ogni annuncio per utente: visto, salvato, scartato, nota, candidatura
CREATE TABLE user_ad_states (
    user_id             BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_ad_id           BIGINT       NOT NULL REFERENCES job_ads(id) ON DELETE CASCADE,
    seen_at             TIMESTAMP,                       -- null = "nuovo" (mai aperto)
    saved               BOOLEAN      NOT NULL DEFAULT FALSE,
    dismissed           BOOLEAN      NOT NULL DEFAULT FALSE, -- scartato: non ricompare nell'elenco
    note                TEXT,
    application_status  VARCHAR(20),                     -- APPLIED, INTERVIEW, OFFER, REJECTED
    applied_at          TIMESTAMP,
    status_changed_at   TIMESTAMP,
    created_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, job_ad_id)
);
CREATE INDEX idx_user_ad_states_ad ON user_ad_states(job_ad_id);
CREATE INDEX idx_user_ad_states_applications ON user_ad_states(user_id, application_status)
    WHERE application_status IS NOT NULL;
