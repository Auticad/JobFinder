-- Fase 15: versioni del CV adattate a un annuncio o alle indicazioni dell'utente (con l'IA o a mano).
-- Il testo e le note della generazione sono cifrati (contesto utente + versione) come per le lettere; dell'annuncio si
-- conserva solo titolo, azienda e indirizzo, così la versione resta leggibile anche se l'annuncio viene poi eliminato.
CREATE TABLE cv_versions (
    id                 BIGSERIAL    PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_ad_id          BIGINT       REFERENCES job_ads(id) ON DELETE SET NULL,
    cv_document_id     BIGINT       REFERENCES cv_documents(id) ON DELETE SET NULL,
    title              VARCHAR(120) NOT NULL,
    language           VARCHAR(2)   CHECK (language IS NULL OR language IN ('it', 'en')),
    source             VARCHAR(6)   NOT NULL CHECK (source IN ('AI', 'MANUAL')),
    edited             BOOLEAN      NOT NULL DEFAULT FALSE,
    content_encrypted  TEXT         NOT NULL,
    report_encrypted   TEXT,
    provider           VARCHAR(20),
    model              VARCHAR(80),
    prompt_version     VARCHAR(30),
    ad_title           VARCHAR(500),
    ad_company         VARCHAR(255),
    ad_url             VARCHAR(1000),
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_cv_versions_user ON cv_versions (user_id, created_at DESC, id DESC);
CREATE INDEX idx_cv_versions_ad ON cv_versions (job_ad_id);
