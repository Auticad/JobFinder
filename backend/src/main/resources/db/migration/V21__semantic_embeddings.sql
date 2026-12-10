-- Fase 7: affinità semantica tra profilo e annunci con embeddings (facoltativa, solo con il consenso dell'utente).
-- I vettori sono array di numeri in PostgreSQL: il coseno si calcola nel backend (poche migliaia di vettori al massimo),
-- quindi non serve l'estensione pgvector né cambiare l'immagine del database.

-- Vettore del testo di un annuncio (dato pubblico, condiviso tra gli utenti che vedono lo stesso annuncio).
-- text_hash: SHA-256 del modello e del testo inviato; se cambia, il vettore si ricalcola.
CREATE TABLE ad_embeddings (
    job_ad_id   BIGINT       PRIMARY KEY REFERENCES job_ads(id) ON DELETE CASCADE,
    model       VARCHAR(60)  NOT NULL,
    text_hash   CHAR(64)     NOT NULL,
    dims        INT          NOT NULL,
    vector      REAL[]       NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- Vettore del profilo dell'utente (titolo, ruoli, competenze, riepilogo). Si cancella con i dati del candidato
-- e quando l'utente revoca il consenso.
CREATE TABLE profile_embeddings (
    user_id     BIGINT       PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    model       VARCHAR(60)  NOT NULL,
    text_hash   CHAR(64)     NOT NULL,
    dims        INT          NOT NULL,
    vector      REAL[]       NOT NULL,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW()
);

-- Peso del nuovo criterio «Affinità semantica»: parte da 0 (escluso), lo attiva l'utente.
ALTER TABLE ranking_preferences ADD COLUMN w_semantic SMALLINT NOT NULL DEFAULT 0 CHECK (w_semantic BETWEEN 0 AND 5);
