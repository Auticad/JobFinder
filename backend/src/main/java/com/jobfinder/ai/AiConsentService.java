package com.jobfinder.ai;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

/** Consenso esplicito e revocabile all'invio di testo a un servizio esterno (una riga attiva per utente e scopo). */
@Service
public class AiConsentService {

    /** Cambia quando cambia l'informativa mostrata all'utente: serve a chiedere di nuovo il consenso. */
    public static final String POLICY_VERSION = "2026-12";

    private final JdbcTemplate jdbc;

    public AiConsentService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public boolean isGranted(long userId, String purpose) {
        Integer n = jdbc.queryForObject("""
                SELECT COUNT(*) FROM ai_consents
                WHERE user_id = ? AND purpose = ? AND revoked_at IS NULL AND policy_version = ?
                """, Integer.class, userId, purpose, POLICY_VERSION);
        return n != null && n > 0;
    }

    public void grant(long userId, String purpose) {
        // un eventuale consenso dato con un'informativa precedente viene chiuso e sostituito
        jdbc.update("UPDATE ai_consents SET revoked_at = NOW() WHERE user_id = ? AND purpose = ? "
                + "AND revoked_at IS NULL AND policy_version <> ?", userId, purpose, POLICY_VERSION);
        jdbc.update("""
                INSERT INTO ai_consents (user_id, purpose, policy_version) VALUES (?, ?, ?)
                ON CONFLICT (user_id, purpose) WHERE revoked_at IS NULL DO NOTHING
                """, userId, purpose, POLICY_VERSION);
    }

    public void revoke(long userId, String purpose) {
        jdbc.update("UPDATE ai_consents SET revoked_at = NOW() WHERE user_id = ? AND purpose = ? AND revoked_at IS NULL",
                userId, purpose);
    }
}
