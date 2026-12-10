-- Fase 6: preferenze della classifica delle offerte.
-- Il punteggio di un annuncio non si salva: si calcola ogni volta da profilo, preferenze e testo dell'annuncio,
-- così non può essere "vecchio" rispetto a ciò che l'utente ha scritto. Qui restano solo i pesi scelti.
-- Peso 0 = criterio escluso; 5 = massima importanza.
CREATE TABLE ranking_preferences (
    user_id           BIGINT       PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    w_skills          SMALLINT     NOT NULL DEFAULT 5 CHECK (w_skills    BETWEEN 0 AND 5),
    w_role            SMALLINT     NOT NULL DEFAULT 4 CHECK (w_role      BETWEEN 0 AND 5),
    w_location        SMALLINT     NOT NULL DEFAULT 3 CHECK (w_location  BETWEEN 0 AND 5),
    w_remote          SMALLINT     NOT NULL DEFAULT 3 CHECK (w_remote    BETWEEN 0 AND 5),
    w_contract        SMALLINT     NOT NULL DEFAULT 2 CHECK (w_contract  BETWEEN 0 AND 5),
    w_salary          SMALLINT     NOT NULL DEFAULT 2 CHECK (w_salary    BETWEEN 0 AND 5),
    w_freshness       SMALLINT     NOT NULL DEFAULT 1 CHECK (w_freshness BETWEEN 0 AND 5),
    wanted_contracts  VARCHAR(200),                       -- tipi di contratto graditi, separati da virgole (ContractType)
    min_salary_year   INT          CHECK (min_salary_year IS NULL OR min_salary_year BETWEEN 0 AND 1000000),
    updated_at        TIMESTAMP    NOT NULL DEFAULT NOW()
);
