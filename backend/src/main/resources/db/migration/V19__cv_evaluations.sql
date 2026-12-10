-- Fase 5: valutazione del CV rispetto a un annuncio (leggibilità + copertura dei requisiti).
-- Il risultato dettagliato (requisiti, brani del CV, suggerimenti) è cifrato; in chiaro restano solo i conteggi per l'elenco.
-- Come le lettere, la valutazione sopravvive alla pulizia degli annunci vecchi: ne restano titolo, azienda e indirizzo.
-- La tabella job_ad_scores (V16) resta per la classifica della fase 6.
CREATE TABLE cv_evaluations (
    id                BIGSERIAL     PRIMARY KEY,
    user_id           BIGINT        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_ad_id         BIGINT        REFERENCES job_ads(id) ON DELETE SET NULL,
    cv_document_id    BIGINT        REFERENCES cv_documents(id) ON DELETE SET NULL,
    cv_filename       VARCHAR(255),
    ad_title          VARCHAR(500),
    ad_company        VARCHAR(255),
    ad_url            VARCHAR(1000),
    result_encrypted  TEXT          NOT NULL,
    must_total        INT           NOT NULL DEFAULT 0,
    must_covered      INT           NOT NULL DEFAULT 0,
    nice_total        INT           NOT NULL DEFAULT 0,
    nice_covered      INT           NOT NULL DEFAULT 0,
    read_warn         INT           NOT NULL DEFAULT 0,
    read_fail         INT           NOT NULL DEFAULT 0,
    provider          VARCHAR(20)   NOT NULL,
    model             VARCHAR(80),
    prompt_version    VARCHAR(30)   NOT NULL,
    created_at        TIMESTAMP     NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_cv_evaluations_user ON cv_evaluations(user_id, created_at DESC);
CREATE INDEX idx_cv_evaluations_ad ON cv_evaluations(user_id, job_ad_id);
