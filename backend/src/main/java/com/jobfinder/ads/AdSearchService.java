package com.jobfinder.ads;

import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;
import com.jobfinder.ads.AdDtos.*;
import com.jobfinder.common.ApiException;
import com.jobfinder.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Ricerca tra gli annunci trovati dai robot dell'utente.
 * Un annuncio è visibile solo se almeno uno dei robot dell'utente lo ha trovato.
 */
@Service
public class AdSearchService {

    static final int MAX_PAGE_SIZE = 100;

    /** Visibili: trovati da un robot dell'utente (u) oppure salvati / con candidatura (st). */
    private static final String VISIBLE =
            "(u.job_ad_id IS NOT NULL OR COALESCE(st.saved, FALSE) OR st.application_status IS NOT NULL)";
    /** Primo ritrovamento; per un annuncio rimasto solo tra i salvati, la data in cui lo si è salvato. */
    private static final String FIRST_FOUND = "COALESCE(u.first_found, st.created_at)";

    private static final String SELECT_ITEM = """
            SELECT a.id, a.source_code, s.name AS source_name, a.title, a.company, a.location,
                   a.description_excerpt, a.remote, a.salary_text, a.contract_text, a.url, a.published_at,
                   COALESCE(u.first_found, st.created_at) AS first_found, st.seen_at IS NULL AS is_new,
                   u.robots::text AS robots_json,
                   COALESCE(st.saved, FALSE) AS saved, COALESCE(st.dismissed, FALSE) AS dismissed, st.note,
                   st.application_status, st.applied_at, st.status_changed_at, st.interview_at, st.review_at
            """;

    private static final Pattern WORD = Pattern.compile("[\\p{L}\\p{N}]+");

    private final NamedParameterJdbcTemplate jdbc;
    private final UserRepository users;
    private final ObjectMapper json;

    public AdSearchService(NamedParameterJdbcTemplate jdbc, UserRepository users, ObjectMapper json) {
        this.jdbc = jdbc;
        this.users = users;
        this.json = json;
    }

    /** Parte comune di ricerca e classifica: FROM + WHERE già composti, con i parametri. */
    private record Built(String from, MapSqlParameterSource params, String tsQuery) {}

    /** Annunci che rispettano i filtri, dal più recente, fino a un massimo; total è il numero di tutti quelli che li rispettano. */
    public record Candidates(List<AdItem> items, long total) {}

    private Built build(long userId, AdSearchQuery q) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("userId", userId);

        // annunci dei robot dell'utente, con i robot che li hanno trovati
        StringBuilder linked = new StringBuilder("""
                SELECT l.job_ad_id,
                       MIN(l.found_at) AS first_found,
                       json_agg(json_build_object('id', r.id, 'name', r.name) ORDER BY r.name) AS robots
                FROM robot_job_ads l
                JOIN search_robots r ON r.id = l.robot_id
                WHERE r.user_id = :userId
                """);
        if (q.robotId() != null) {
            linked.append(" AND l.robot_id = :robotId");
            p.addValue("robotId", q.robotId());
        }
        linked.append(" GROUP BY l.job_ad_id");

        List<String> where = new ArrayList<>();
        // visibili: trovati dai robot dell'utente, oppure salvati / con candidatura (anche se il robot non c'è più)
        where.add(q.robotId() != null ? "u.job_ad_id IS NOT NULL" : VISIBLE);
        where.add(stateCondition(q.state()));
        String tsQuery = toTsQuery(q.q());
        if (tsQuery != null) {
            where.add("a.search_vector @@ to_tsquery('simple', :tsq)");
            p.addValue("tsq", tsQuery);
        }
        if (q.source() != null && !q.source().isBlank()) {
            where.add("a.source_code = :source");
            p.addValue("source", q.source());
        }
        if (q.days() != null && q.days() > 0) {
            where.add("COALESCE(a.published_at, " + FIRST_FOUND + ") >= NOW() - make_interval(days => :days)");
            p.addValue("days", q.days());
        }
        if (q.remote() != null) {
            where.add("a.remote = :remote");
            p.addValue("remote", q.remote());
        }
        if (q.location() != null && !q.location().isBlank()) {
            where.add("a.location ILIKE :location");
            p.addValue("location", "%" + escapeLike(q.location().trim()) + "%");
        }

        String from = " FROM job_ads a LEFT JOIN (" + linked + ") u ON u.job_ad_id = a.id"
                + " LEFT JOIN user_ad_states st ON st.job_ad_id = a.id AND st.user_id = :userId"
                + " JOIN job_sources s ON s.code = a.source_code"
                + " WHERE " + String.join(" AND ", where);
        return new Built(from, p, tsQuery);
    }

    private static final String BY_DATE = "COALESCE(a.published_at, " + FIRST_FOUND + ") DESC";

    public AdPage search(String username, AdSearchQuery q) {
        int size = Math.max(1, Math.min(q.size(), MAX_PAGE_SIZE));
        int page = Math.max(0, q.page());
        Built b = build(userId(username), q);
        MapSqlParameterSource p = b.params();
        String tsQuery = b.tsQuery();

        long total = jdbc.queryForObject("SELECT COUNT(*)" + b.from(), p, Long.class);

        String byDate = BY_DATE;
        String order = switch (q.sort() == null ? "date" : q.sort()) {
            case "relevance" -> tsQuery != null
                    ? "ts_rank(a.search_vector, to_tsquery('simple', :tsq)) DESC, " + byDate
                    : byDate;
            case "found" -> FIRST_FOUND + " DESC";
            case "status" -> "st.status_changed_at DESC NULLS LAST, " + byDate;
            default -> byDate;
        };
        p.addValue("limit", size).addValue("offset", (long) page * size);

        List<AdItem> items = jdbc.query(SELECT_ITEM + b.from() + " ORDER BY " + order + ", a.id DESC LIMIT :limit OFFSET :offset", p, mapper());

        int totalPages = (int) ((total + size - 1) / size);
        return new AdPage(items, page, size, total, totalPages);
    }

    /** Per la classifica: tutti gli annunci che rispettano i filtri (fino a cap), dal più recente. */
    public Candidates candidates(String username, AdSearchQuery q, int cap) {
        Built b = build(userId(username), q);
        MapSqlParameterSource p = b.params();
        long total = jdbc.queryForObject("SELECT COUNT(*)" + b.from(), p, Long.class);
        p.addValue("limit", cap);
        List<AdItem> items = jdbc.query(SELECT_ITEM + b.from() + " ORDER BY " + BY_DATE + ", a.id DESC LIMIT :limit", p, mapper());
        return new Candidates(items, total);
    }

    public AdItem get(String username, long adId) {
        return get(username, adId, true);
    }

    /**
     * visibleOnly=false serve dopo una modifica dello stato: togliendo dai salvati un annuncio che nessun robot
     * trova più, l'annuncio non è più visibile ma la risposta deve comunque descriverlo (altrimenti l'operazione fallirebbe).
     */
    AdItem get(String username, long adId, boolean visibleOnly) {
        MapSqlParameterSource p = new MapSqlParameterSource()
                .addValue("userId", userId(username)).addValue("adId", adId);
        List<AdItem> found = jdbc.query(SELECT_ITEM + """
                FROM job_ads a
                LEFT JOIN (SELECT l.job_ad_id, MIN(l.found_at) AS first_found,
                             json_agg(json_build_object('id', r.id, 'name', r.name) ORDER BY r.name) AS robots
                      FROM robot_job_ads l JOIN search_robots r ON r.id = l.robot_id
                      WHERE r.user_id = :userId AND l.job_ad_id = :adId
                      GROUP BY l.job_ad_id) u ON u.job_ad_id = a.id
                LEFT JOIN user_ad_states st ON st.job_ad_id = a.id AND st.user_id = :userId
                JOIN job_sources s ON s.code = a.source_code
                WHERE a.id = :adId
                """ + (visibleOnly ? " AND " + VISIBLE : ""), p, mapper());
        if (found.isEmpty()) throw ApiException.notFound("Annuncio non trovato");
        return found.get(0);
    }

    /** Conteggi per le schede di stato (senza gli altri filtri). */
    public AdCounts counts(String username) {
        MapSqlParameterSource p = new MapSqlParameterSource("userId", userId(username));
        return jdbc.queryForObject("""
                SELECT COUNT(*) FILTER (WHERE NOT COALESCE(st.dismissed, FALSE)) AS active,
                       COUNT(*) FILTER (WHERE NOT COALESCE(st.dismissed, FALSE) AND st.seen_at IS NULL) AS fresh,
                       COUNT(*) FILTER (WHERE st.saved AND NOT st.dismissed) AS saved,
                       COUNT(*) FILTER (WHERE st.application_status IS NOT NULL) AS applied,
                       COUNT(*) FILTER (WHERE st.dismissed) AS dismissed
                FROM job_ads a
                LEFT JOIN (SELECT DISTINCT l.job_ad_id FROM robot_job_ads l
                           JOIN search_robots r ON r.id = l.robot_id WHERE r.user_id = :userId) u ON u.job_ad_id = a.id
                LEFT JOIN user_ad_states st ON st.job_ad_id = a.id AND st.user_id = :userId
                WHERE
                """ + VISIBLE, p, (rs, i) -> new AdCounts(rs.getLong("active"), rs.getLong("fresh"),
                rs.getLong("saved"), rs.getLong("applied"), rs.getLong("dismissed")));
    }

    /** True se l'annuncio è visibile all'utente (trovato da un suo robot, oppure salvato / con candidatura). */
    boolean isVisible(long userId, long adId) {
        return Boolean.TRUE.equals(jdbc.queryForObject("""
                SELECT EXISTS (SELECT 1 FROM robot_job_ads l JOIN search_robots r ON r.id = l.robot_id
                               WHERE r.user_id = :userId AND l.job_ad_id = :adId)
                    OR EXISTS (SELECT 1 FROM user_ad_states st WHERE st.user_id = :userId AND st.job_ad_id = :adId
                               AND (st.saved OR st.application_status IS NOT NULL))
                """, new MapSqlParameterSource().addValue("userId", userId).addValue("adId", adId), Boolean.class));
    }

    private static String stateCondition(String state) {
        return switch (state == null || state.isBlank() ? "active" : state) {
            case "new" -> "st.seen_at IS NULL AND NOT COALESCE(st.dismissed, FALSE)";
            case "saved" -> "COALESCE(st.saved, FALSE) AND NOT st.dismissed";
            case "applied" -> "st.application_status IS NOT NULL";
            case "dismissed" -> "COALESCE(st.dismissed, FALSE)";
            case "active" -> "NOT COALESCE(st.dismissed, FALSE)";
            default -> throw ApiException.badRequest("Stato non valido: " + state);
        };
    }

    /** Ogni parola diventa un prefisso ("dev" trova "developer"); tutte devono essere presenti. */
    static String toTsQuery(String q) {
        if (q == null) return null;
        List<String> parts = new ArrayList<>();
        Matcher m = WORD.matcher(q.toLowerCase());
        while (m.find() && parts.size() < 10) parts.add(m.group() + ":*");
        return parts.isEmpty() ? null : String.join(" & ", parts);
    }

    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    private RowMapper<AdItem> mapper() {
        return (rs, i) -> new AdItem(
                rs.getLong("id"), rs.getString("source_code"), rs.getString("source_name"), rs.getString("title"),
                rs.getString("company"), rs.getString("location"), rs.getString("description_excerpt"),
                rs.getBoolean("remote"), rs.getString("salary_text"), rs.getString("contract_text"),
                rs.getString("url"), toLdt(rs.getTimestamp("published_at")), toLdt(rs.getTimestamp("first_found")),
                rs.getBoolean("is_new"), robots(rs.getString("robots_json")),
                rs.getBoolean("saved"), rs.getBoolean("dismissed"), rs.getString("note"),
                rs.getString("application_status"), toLdt(rs.getTimestamp("applied_at")),
                toLdt(rs.getTimestamp("status_changed_at")),
                toLdt(rs.getTimestamp("interview_at")), toLdt(rs.getTimestamp("review_at")));
    }

    private List<RobotRef> robots(String raw) {
        try {
            return raw == null ? List.of() : json.readValue(raw, new TypeReference<List<RobotRef>>() {});
        } catch (Exception e) {
            return List.of();
        }
    }

    public long userId(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }

    private static LocalDateTime toLdt(Timestamp t) {
        return t == null ? null : t.toLocalDateTime();
    }
}
