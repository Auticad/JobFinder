-- Fase 6: notifiche dentro il sito e preferenze email di ogni utente.

CREATE TABLE notifications (
    id          BIGSERIAL    PRIMARY KEY,
    user_id     BIGINT       NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    type        VARCHAR(30)  NOT NULL,      -- NEW_ADS, ROBOT_FAILING, DIGEST_SENT
    title       VARCHAR(200) NOT NULL,
    body        VARCHAR(1000),
    link        VARCHAR(500),               -- percorso nel portale, es. /?robotId=3&state=new
    robot_id    BIGINT       REFERENCES search_robots(id) ON DELETE CASCADE,
    created_at  TIMESTAMP    NOT NULL DEFAULT NOW(),
    read_at     TIMESTAMP
);
CREATE INDEX idx_notifications_user ON notifications(user_id, created_at DESC);
CREATE INDEX idx_notifications_unread ON notifications(user_id) WHERE read_at IS NULL;

-- Preferenze di notifica; senza riga valgono i default (riepilogo alle 8, avvisi sui robot in errore)
CREATE TABLE user_notification_settings (
    user_id          BIGINT    PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    email_digest     BOOLEAN   NOT NULL DEFAULT TRUE,
    digest_hour      SMALLINT  NOT NULL DEFAULT 8 CHECK (digest_hour BETWEEN 0 AND 23),
    email_failures   BOOLEAN   NOT NULL DEFAULT TRUE,
    last_digest_at   TIMESTAMP,
    updated_at       TIMESTAMP NOT NULL DEFAULT NOW()
);
