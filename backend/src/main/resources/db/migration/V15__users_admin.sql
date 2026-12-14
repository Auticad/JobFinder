-- Fase 7: utenti creati dall'admin con password temporanea, recupero password, ultimo accesso.

ALTER TABLE users
    ADD COLUMN must_change_password BOOLEAN   NOT NULL DEFAULT FALSE,
    ADD COLUMN password_changed_at  TIMESTAMP,          -- le sessioni (token) emesse prima non valgono più
    ADD COLUMN last_login_at        TIMESTAMP,
    ADD COLUMN updated_at           TIMESTAMP NOT NULL DEFAULT NOW();

-- Link "password dimenticata": si salva solo l'impronta SHA-256 del codice inviato per email
CREATE TABLE password_reset_tokens (
    id          BIGSERIAL   PRIMARY KEY,
    user_id     BIGINT      NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  VARCHAR(64) NOT NULL UNIQUE,
    expires_at  TIMESTAMP   NOT NULL,
    used_at     TIMESTAMP,
    created_at  TIMESTAMP   NOT NULL DEFAULT NOW()
);
CREATE INDEX idx_password_reset_user ON password_reset_tokens(user_id, created_at DESC);
