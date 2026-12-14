-- Fase 12: allenamento ai colloqui. Per ogni utente si ricorda, domanda per domanda, se la sapeva o se va ripassata.
-- question_id è l'id della domanda nel banco (es. java-05): il banco sta nei file del programma, non nel database,
-- quindi qui non c'è una chiave esterna; le righe di domande poi tolte dal banco sono innocue e si ignorano in lettura.
CREATE TABLE interview_progress (
    user_id      BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    question_id  VARCHAR(60) NOT NULL,
    status       VARCHAR(10) NOT NULL CHECK (status IN ('KNOWN', 'REVIEW')),
    updated_at   TIMESTAMP   NOT NULL DEFAULT NOW(),
    PRIMARY KEY (user_id, question_id)
);
