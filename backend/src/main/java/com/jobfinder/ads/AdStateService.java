package com.jobfinder.ads;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdDtos.AdStatePatch;
import com.jobfinder.common.ApiException;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Set;

/**
 * Stato personale degli annunci (tabella user_ad_states).
 * Regole: scartare toglie dai salvati; salvare o candidarsi toglie dagli scartati; ogni azione segna come visto.
 */
@Service
public class AdStateService {

    /** Stati della candidatura, nell'ordine delle colonne. */
    public static final Set<String> APPLICATION_STATUSES = Set.of("APPLIED", "INTERVIEW", "OFFER", "REJECTED");
    static final int MAX_NOTE = 5000;

    private final NamedParameterJdbcTemplate jdbc;
    private final AdSearchService search;

    public AdStateService(NamedParameterJdbcTemplate jdbc, AdSearchService search) {
        this.jdbc = jdbc;
        this.search = search;
    }

    @Transactional
    public AdItem update(String username, long adId, AdStatePatch patch) {
        long userId = search.userId(username);
        if (!search.isVisible(userId, adId)) throw ApiException.notFound("Annuncio non trovato");

        String status = patch.applicationStatus() == null ? null : patch.applicationStatus().trim().toUpperCase(Locale.ROOT);
        if (status != null && !status.isEmpty() && !status.equals("NONE") && !APPLICATION_STATUSES.contains(status)) {
            throw ApiException.badRequest("Stato della candidatura non valido: " + patch.applicationStatus());
        }
        if (patch.note() != null && patch.note().length() > MAX_NOTE) {
            throw ApiException.badRequest("La nota può essere lunga al massimo " + MAX_NOTE + " caratteri");
        }

        boolean clearsStatus = status != null && (status.isEmpty() || status.equals("NONE"));
        boolean setsStatus = status != null && !clearsStatus;
        boolean saving = Boolean.TRUE.equals(patch.saved());
        boolean dismissing = Boolean.TRUE.equals(patch.dismissed());

        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("userId", userId).addValue("adId", adId)
                // "visto": esplicito, oppure implicito con qualunque altra azione
                .addValue("seen", patch.seen())
                .addValue("anyAction", patch.saved() != null || patch.dismissed() != null || patch.note() != null || status != null)
                .addValue("saved", dismissing ? Boolean.FALSE : patch.saved())
                .addValue("dismissed", saving || setsStatus ? Boolean.FALSE : patch.dismissed())
                .addValue("noteSet", patch.note() != null)
                .addValue("note", patch.note() == null || patch.note().isBlank() ? null : patch.note().trim())
                .addValue("statusSet", status != null)
                .addValue("status", setsStatus ? status : null);

        jdbc.update("""
                INSERT INTO user_ad_states (user_id, job_ad_id) VALUES (:userId, :adId)
                ON CONFLICT (user_id, job_ad_id) DO NOTHING
                """, p);
        jdbc.update("""
                UPDATE user_ad_states SET
                    seen_at = CASE
                        WHEN CAST(:seen AS BOOLEAN) IS FALSE THEN NULL
                        WHEN CAST(:seen AS BOOLEAN) IS TRUE OR :anyAction THEN COALESCE(seen_at, NOW())
                        ELSE seen_at END,
                    saved = COALESCE(CAST(:saved AS BOOLEAN), saved),
                    dismissed = COALESCE(CAST(:dismissed AS BOOLEAN), dismissed),
                    note = CASE WHEN :noteSet THEN CAST(:note AS TEXT) ELSE note END,
                    applied_at = CASE
                        WHEN :statusSet AND CAST(:status AS VARCHAR) IS NULL THEN NULL
                        WHEN :statusSet THEN COALESCE(applied_at, NOW())
                        ELSE applied_at END,
                    status_changed_at = CASE
                        WHEN :statusSet AND application_status IS DISTINCT FROM CAST(:status AS VARCHAR) THEN
                            CASE WHEN CAST(:status AS VARCHAR) IS NULL THEN NULL ELSE NOW() END
                        ELSE status_changed_at END,
                    application_status = CASE WHEN :statusSet THEN CAST(:status AS VARCHAR) ELSE application_status END,
                    updated_at = NOW()
                WHERE user_id = :userId AND job_ad_id = :adId
                """, p);
        return search.get(username, adId);
    }

    /** Segna come visti gli annunci non ancora visti dei robot dell'utente (o di un solo robot). */
    @Transactional
    public int markAllSeen(String username, Long robotId) {
        MapSqlParameterSource p = new MapSqlParameterSource("userId", search.userId(username)).addValue("robotId", robotId);
        return jdbc.update("""
                INSERT INTO user_ad_states (user_id, job_ad_id, seen_at)
                SELECT DISTINCT :userId, l.job_ad_id, NOW()
                FROM robot_job_ads l JOIN search_robots r ON r.id = l.robot_id
                WHERE r.user_id = :userId AND (CAST(:robotId AS BIGINT) IS NULL OR r.id = :robotId)
                ON CONFLICT (user_id, job_ad_id) DO UPDATE SET seen_at = NOW(), updated_at = NOW()
                WHERE user_ad_states.seen_at IS NULL
                """, p);
    }
}
