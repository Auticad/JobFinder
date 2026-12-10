package com.jobfinder.candidate;

import com.jobfinder.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Profilo del candidato, compilato a mano dall'utente (competenze, esperienze, lingue, località, preferenze).
 * Non è cifrato: serve a filtrare e ordinare le offerte (Fase 6) e contiene solo ciò che l'utente scrive qui.
 * Tutti i testi vengono ripuliti da caratteri di controllo e invisibili e sono mostrati dal frontend come testo semplice.
 */
@Service
public class CandidateProfileService {

    static final int MAX_ITEMS = 40;
    static final int MAX_ITEM_CHARS = 60;
    static final Set<String> REMOTE = Set.of("ONSITE", "HYBRID", "REMOTE", "ANY");

    public record Profile(String headline, String summary, String experience, List<String> skills, List<String> languages,
                          Integer yearsExperience, List<String> desiredRoles, List<String> desiredLocations,
                          String remotePreference, LocalDateTime updatedAt) {}

    private final JdbcTemplate jdbc;

    public CandidateProfileService(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Profilo salvato, o uno vuoto se l'utente non l'ha ancora compilato. */
    public Profile get(long userId) {
        List<Profile> rows = jdbc.query("""
                SELECT headline, summary, experience, skills, languages, years_experience, desired_roles,
                       desired_locations, remote_preference, updated_at
                FROM candidate_profiles WHERE user_id = ?
                """, (rs, i) -> new Profile(rs.getString("headline"), rs.getString("summary"), rs.getString("experience"),
                split(rs.getString("skills")), split(rs.getString("languages")),
                (Integer) rs.getObject("years_experience"), split(rs.getString("desired_roles")),
                split(rs.getString("desired_locations")), rs.getString("remote_preference"),
                rs.getTimestamp("updated_at").toLocalDateTime()), userId);
        return rows.isEmpty()
                ? new Profile("", "", "", List.of(), List.of(), null, List.of(), List.of(), "ANY", null)
                : rows.get(0);
    }

    public Profile save(long userId, Profile in) {
        String headline = limited(TextCleaner.line(in.headline()), 200, "Il titolo professionale");
        String summary = limited(TextCleaner.multiline(in.summary()), 3000, "Il riepilogo");
        String experience = limited(TextCleaner.multiline(in.experience()), 8000, "Le esperienze");
        List<String> skills = skillItems(in.skills());
        List<String> languages = items(in.languages(), "Le lingue");
        List<String> roles = items(in.desiredRoles(), "I ruoli desiderati");
        List<String> locations = items(in.desiredLocations(), "Le località");
        Integer years = in.yearsExperience();
        if (years != null && (years < 0 || years > 60)) {
            throw ApiException.badRequest("Gli anni di esperienza devono essere tra 0 e 60");
        }
        String remote = in.remotePreference() == null || in.remotePreference().isBlank() ? "ANY" : in.remotePreference().trim();
        if (!REMOTE.contains(remote)) throw ApiException.badRequest("Preferenza di lavoro da remoto non valida");

        jdbc.update("""
                INSERT INTO candidate_profiles (user_id, headline, summary, experience, skills, languages, years_experience,
                                                desired_roles, desired_locations, remote_preference)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                ON CONFLICT (user_id) DO UPDATE SET headline = EXCLUDED.headline, summary = EXCLUDED.summary,
                    experience = EXCLUDED.experience, skills = EXCLUDED.skills, languages = EXCLUDED.languages,
                    years_experience = EXCLUDED.years_experience, desired_roles = EXCLUDED.desired_roles,
                    desired_locations = EXCLUDED.desired_locations, remote_preference = EXCLUDED.remote_preference,
                    updated_at = NOW()
                """, userId, headline, summary, experience, join(skills), join(languages), years, join(roles), join(locations), remote);
        return get(userId);
    }

    // ---------- pulizia ----------

    private static String limited(String s, int max, String label) {
        if (s.length() > max) throw ApiException.badRequest(label + " è troppo lungo (massimo " + max + " caratteri)");
        return s;
    }

    /**
     * Competenze con alias: ogni voce è «Nome | alias | alias». Nome e alias sono puliti e senza doppioni (maiuscole ignorate);
     * due voci con lo stesso nome valgono come una sola. Il limite di lunghezza vale per ogni singola forma.
     */
    static List<String> skillItems(List<String> raw) {
        final String label = "Le competenze";
        if (raw == null) return List.of();
        Set<String> seenNames = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String r : raw) {
            if (r == null) continue;
            Set<String> forms = new LinkedHashSet<>();
            Set<String> seenForms = new LinkedHashSet<>();
            for (String part : r.split("\\" + SkillTerms.SEPARATOR)) {
                String t = TextCleaner.line(part.replace(',', ' ').replace('\n', ' '));
                if (t.isEmpty()) continue;
                if (t.length() > MAX_ITEM_CHARS) {
                    throw ApiException.badRequest(label + ": ogni voce o alias può avere al massimo " + MAX_ITEM_CHARS + " caratteri");
                }
                if (seenForms.add(t.toLowerCase())) forms.add(t);
            }
            if (forms.isEmpty()) continue;
            if (forms.size() - 1 > SkillTerms.MAX_ALIASES) {
                throw ApiException.badRequest(label + ": al massimo " + SkillTerms.MAX_ALIASES + " alias per competenza");
            }
            String name = forms.iterator().next();
            if (seenNames.add(name.toLowerCase())) out.add(String.join(" | ", forms));
        }
        if (out.size() > MAX_ITEMS) throw ApiException.badRequest(label + ": al massimo " + MAX_ITEMS + " voci");
        return out;
    }

    /** Elenco senza vuoti né doppioni (maiuscole ignorate); niente virgole dentro una voce, perché separano le voci. */
    static List<String> items(List<String> raw, String label) {
        if (raw == null) return List.of();
        Set<String> seen = new LinkedHashSet<>();
        List<String> out = new ArrayList<>();
        for (String r : raw) {
            String t = TextCleaner.line(r == null ? "" : r.replace(',', ' ').replace('\n', ' '));
            if (t.isEmpty()) continue;
            if (t.length() > MAX_ITEM_CHARS) {
                throw ApiException.badRequest(label + ": ogni voce può avere al massimo " + MAX_ITEM_CHARS + " caratteri");
            }
            if (seen.add(t.toLowerCase())) out.add(t);
        }
        if (out.size() > MAX_ITEMS) throw ApiException.badRequest(label + ": al massimo " + MAX_ITEMS + " voci");
        return out;
    }

    private static String join(List<String> l) {
        return String.join(", ", l);
    }

    private static List<String> split(String s) {
        if (s == null || s.isBlank()) return List.of();
        return Arrays.stream(s.split(",")).map(String::strip).filter(x -> !x.isEmpty()).toList();
    }
}
