-- Fase 2: fondamenta per sessione su cookie, profilo candidato, CV, valutazioni, lettere e uso dell'IA.
-- I dati personali (contenuto dei CV, testo estratto, lettere, risposte in cache) si salvano cifrati
-- dall'applicazione (AES-256-GCM): in questo schema le colonne "*_encrypted" non contengono mai testo in chiaro.

-- Descrizione completa dell'annuncio (finora si salvava solo un estratto): serve alla valutazione e alle lettere
ALTER TABLE job_ads ADD COLUMN description_full TEXT;

-- ---------- Sessione ----------
-- Token di rinnovo: si salva solo l'impronta SHA-256. Ogni uso lo sostituisce con uno nuovo della stessa
-- "famiglia"; se un token già usato ricompare oltre la tolleranza, l'intera famiglia viene revocata.
CREATE TABLE refresh_tokens (
    id                 BIGSERIAL    PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    family_id          VARCHAR(36)  NOT NULL,
    token_hash         VARCHAR(64)  NOT NULL UNIQUE,
    family_started_at  TIMESTAMP    NOT NULL,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    expires_at         TIMESTAMP    NOT NULL,
    used_at            TIMESTAMP,
    revoked_at         TIMESTAMP
);
CREATE INDEX idx_refresh_tokens_user ON refresh_tokens(user_id);
CREATE INDEX idx_refresh_tokens_family ON refresh_tokens(family_id);
CREATE INDEX idx_refresh_tokens_expires ON refresh_tokens(expires_at);

-- ---------- Profilo candidato e CV ----------
CREATE TABLE candidate_profiles (
    id                 BIGSERIAL    PRIMARY KEY,
    user_id            BIGINT       NOT NULL UNIQUE REFERENCES users(id) ON DELETE CASCADE,
    headline           VARCHAR(200),
    summary            TEXT,
    skills             TEXT,                       -- elenco separato da virgole
    languages          TEXT,
    years_experience   INT,
    desired_roles      TEXT,
    desired_locations  TEXT,
    remote_preference  VARCHAR(10),                -- ONSITE, HYBRID, REMOTE, ANY
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    updated_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);

CREATE TABLE cv_documents (
    id                 BIGSERIAL    PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    filename           VARCHAR(255) NOT NULL,
    content_type       VARCHAR(100) NOT NULL,
    size_bytes         INT          NOT NULL,
    sha256             VARCHAR(64)  NOT NULL,      -- impronta del file in chiaro (riconosce i duplicati)
    content_encrypted  BYTEA        NOT NULL,
    text_encrypted     TEXT,                       -- testo estratto dal file
    parse_status       VARCHAR(10)  NOT NULL DEFAULT 'PENDING',   -- PENDING, OK, FAILED
    is_current         BOOLEAN      NOT NULL DEFAULT TRUE,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW(),
    UNIQUE (user_id, sha256)
);
CREATE INDEX idx_cv_documents_user ON cv_documents(user_id, created_at DESC);

-- ---------- Valutazioni e lettere ----------
-- Punteggi spiegabili: kind = RANKING (classifica delle offerte) oppure ATS (CV rispetto a un annuncio).
-- details_json contiene i criteri e i contributi, non solo il numero finale.
CREATE TABLE job_ad_scores (
    id               BIGSERIAL     PRIMARY KEY,
    user_id          BIGINT        NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_ad_id        BIGINT        NOT NULL REFERENCES job_ads(id) ON DELETE CASCADE,
    kind             VARCHAR(10)   NOT NULL,
    cv_document_id   BIGINT        REFERENCES cv_documents(id) ON DELETE SET NULL,
    score            NUMERIC(5,2),
    details_json     TEXT          NOT NULL,
    method_version   VARCHAR(30)   NOT NULL,
    created_at       TIMESTAMP     NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_job_ad_scores_user ON job_ad_scores(user_id, kind, job_ad_id);

CREATE TABLE generated_letters (
    id                 BIGSERIAL    PRIMARY KEY,
    user_id            BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    job_ad_id          BIGINT       NOT NULL REFERENCES job_ads(id) ON DELETE CASCADE,
    cv_document_id     BIGINT       REFERENCES cv_documents(id) ON DELETE SET NULL,
    content_encrypted  TEXT         NOT NULL,
    provider           VARCHAR(20)  NOT NULL,
    model              VARCHAR(80),
    prompt_version     VARCHAR(30)  NOT NULL,
    created_at         TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_generated_letters_user ON generated_letters(user_id, created_at DESC);

-- ---------- Intelligenza artificiale ----------
-- Consenso esplicito (e revocabile) all'invio di testo a un servizio esterno; una sola riga attiva per scopo
CREATE TABLE ai_consents (
    id              BIGSERIAL    PRIMARY KEY,
    user_id         BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    purpose         VARCHAR(30)  NOT NULL,
    policy_version  VARCHAR(20)  NOT NULL,
    granted_at      TIMESTAMP    NOT NULL DEFAULT NOW(),
    revoked_at      TIMESTAMP
);
CREATE UNIQUE INDEX uq_ai_consents_active ON ai_consents(user_id, purpose) WHERE revoked_at IS NULL;

-- Registro delle chiamate: quota giornaliera per utente e budget mensile (costo in milionesimi di dollaro)
CREATE TABLE ai_usage (
    id               BIGSERIAL    PRIMARY KEY,
    user_id          BIGINT       REFERENCES users(id) ON DELETE SET NULL,
    provider         VARCHAR(20)  NOT NULL,
    model            VARCHAR(80),
    purpose          VARCHAR(30)  NOT NULL,
    input_tokens     INT          NOT NULL DEFAULT 0,
    output_tokens    INT          NOT NULL DEFAULT 0,
    cost_micro_usd   BIGINT       NOT NULL DEFAULT 0,
    cache_hit        BOOLEAN      NOT NULL DEFAULT FALSE,
    created_at       TIMESTAMP    NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_ai_usage_user_day ON ai_usage(user_id, created_at);
CREATE INDEX idx_ai_usage_created ON ai_usage(created_at);

-- Risposte già ottenute: stessa chiave (utente + provider + modello + versione del prompt + contenuto) = nessuna nuova chiamata
CREATE TABLE ai_cache (
    id                  BIGSERIAL    PRIMARY KEY,
    cache_key           VARCHAR(64)  NOT NULL UNIQUE,
    user_id             BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    provider            VARCHAR(20)  NOT NULL,
    model               VARCHAR(80),
    prompt_version      VARCHAR(30)  NOT NULL,
    response_encrypted  TEXT         NOT NULL,
    created_at          TIMESTAMP    NOT NULL DEFAULT NOW(),
    expires_at          TIMESTAMP    NOT NULL
);
CREATE INDEX idx_ai_cache_expires ON ai_cache(expires_at);
