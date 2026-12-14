-- Fase 14: simulazione di colloquio. Si conservano solo i punteggi di ogni sessione, per vedere i progressi nel tempo:
-- il testo delle risposte dell'utente non viene salvato. question_id è l'id della domanda nel banco (nei file del
-- programma, non nel database): niente chiave esterna, le domande poi tolte dal banco si ignorano in lettura.
CREATE TABLE interview_simulation (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW(),
    lang        VARCHAR(2)   NOT NULL CHECK (lang IN ('it', 'en')),
    kind        VARCHAR(5)   NOT NULL CHECK (kind IN ('tech', 'hr', 'mixed')),
    total       INT          NOT NULL CHECK (total > 0),
    skipped     INT          NOT NULL CHECK (skipped >= 0),
    evaluated   INT          NOT NULL CHECK (evaluated >= 0),
    average     NUMERIC(3,1) NOT NULL CHECK (average >= 0 AND average <= 10),
    provider    VARCHAR(20),
    model       VARCHAR(80)
);
CREATE INDEX idx_interview_simulation_user ON interview_simulation (user_id, id DESC);

CREATE TABLE interview_simulation_item (
    simulation_id BIGINT      NOT NULL REFERENCES interview_simulation(id) ON DELETE CASCADE,
    position      INT         NOT NULL,
    question_id   VARCHAR(60) NOT NULL,
    skipped       BOOLEAN     NOT NULL,
    score         INT         CHECK (score >= 0 AND score <= 10),   -- vuoto se saltata o non valutata dall'IA
    PRIMARY KEY (simulation_id, position)
);
