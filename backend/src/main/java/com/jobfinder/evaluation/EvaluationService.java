package com.jobfinder.evaluation;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.ai.AiDocument;
import com.jobfinder.ai.AiRequest;
import com.jobfinder.ai.AiResult;
import com.jobfinder.ai.AiService;
import com.jobfinder.candidate.CandidateProfileService;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import com.jobfinder.candidate.CvService;
import com.jobfinder.common.ApiException;
import com.jobfinder.evaluation.Coverage.RequirementResult;
import com.jobfinder.evaluation.Coverage.Summary;
import com.jobfinder.evaluation.RequirementParser.Parsed;
import com.jobfinder.evaluation.Suggestions.Suggestion;
import com.jobfinder.settings.SecretCipher;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Valutazione del CV corrente rispetto a un annuncio, in tre parti verificabili:
 * 1) leggibilità del file (controlli del programma); 2) requisiti dell'annuncio (l'IA li elenca, il programma
 * controlla che le citazioni esistano); 3) copertura nel CV (confronto del programma, con il brano come prova).
 * Al servizio di IA va solo il testo dell'annuncio. Non esiste un punteggio unico: gli ATS veri non sono noti.
 * Il risultato dettagliato è cifrato nel database; una nuova valutazione dello stesso annuncio con lo stesso CV
 * sostituisce la precedente.
 */
@Service
public class EvaluationService {

    private static final Logger log = LoggerFactory.getLogger(EvaluationService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final int MAX_EVALUATIONS_PER_USER = 200;
    static final int MAX_PROFILE_CHARS = 12_000;

    /** Dettaglio completo di una valutazione. {@code adTextChars}: lunghezza del testo dell'annuncio usato. */
    public record Result(List<RequirementResult> requirements, Summary summary, CvReadability.Report readability,
                         List<Suggestion> suggestions, int droppedRequirements, int adTextChars) {}

    /** Una valutazione. In elenco {@code result} è null; {@code cached} è true solo subito dopo la creazione. */
    public record Evaluation(long id, Long adId, String adTitle, String adCompany, String adUrl, String cvFilename,
                             int mustTotal, int mustCovered, int niceTotal, int niceCovered, int readWarn, int readFail,
                             LocalDateTime createdAt, String provider, String model, Result result, boolean cached) {}

    /** Leggibilità del CV corrente, senza IA. */
    public record ReadabilityResult(long cvId, String filename, CvReadability.Report report) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SecretCipher cipher;
    private final AiService ai;
    private final AdSearchService ads;
    private final CvService cvs;
    private final CandidateProfileService profiles;
    private final UserRepository users;

    public EvaluationService(JdbcTemplate jdbc, TransactionTemplate tx, SecretCipher cipher, AiService ai, AdSearchService ads,
                             CvService cvs, CandidateProfileService profiles, UserRepository users) {
        this.jdbc = jdbc;
        this.tx = tx;
        this.cipher = cipher;
        this.ai = ai;
        this.ads = ads;
        this.cvs = cvs;
        this.profiles = profiles;
        this.users = users;
    }

    // ---------- leggibilità (senza IA) ----------

    public ReadabilityResult readability(long userId) {
        CvService.CurrentCvDetails cv = cvs.currentDetails(userId)
                .orElseThrow(() -> ApiException.notFound("Non c'è un CV corrente: caricane uno"));
        return new ReadabilityResult(cv.id(), cv.filename(), CvReadability.analyze(
                new CvReadability.FileInfo(cv.filename(), cv.contentType(), cv.sizeBytes(), cv.pages()), cv.text()));
    }

    // ---------- valutazione ----------

    public Evaluation evaluate(String username, Long adId) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
        long userId = user.getId();
        if (adId == null) throw ApiException.badRequest("Indica l'annuncio");

        AdItem ad = ads.get(username, adId);   // 404 se l'annuncio non è tra quelli dell'utente
        CvService.CurrentCvDetails cv = cvs.currentDetails(userId)
                .orElseThrow(() -> ApiException.badRequest("Carica un CV prima di valutarlo"));
        boolean replaces = count("SELECT COUNT(*) FROM cv_evaluations WHERE user_id = ? AND job_ad_id = ? AND cv_document_id = ?",
                userId, ad.id(), cv.id()) > 0;
        if (!replaces && count("SELECT COUNT(*) FROM cv_evaluations WHERE user_id = ?", userId) >= MAX_EVALUATIONS_PER_USER) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Hai raggiunto il massimo di " + MAX_EVALUATIONS_PER_USER + " valutazioni: eliminane qualcuna");
        }

        List<String> fullRows = jdbc.query("SELECT left(description_full, ?) FROM job_ads WHERE id = ?",
                (rs, i) -> rs.getString(1), EvaluationPrompts.MAX_DESCRIPTION_CHARS, ad.id());
        String fullDescription = fullRows.isEmpty() ? null : fullRows.get(0);
        String adText = EvaluationPrompts.adText(ad, fullDescription);
        AiResult ai1 = ai.run(userId, new AiRequest(EvaluationPrompts.PURPOSE, EvaluationPrompts.VERSION,
                EvaluationPrompts.INSTRUCTIONS, List.of(new AiDocument("annuncio", adText)), EvaluationPrompts.TASK,
                EvaluationPrompts.MAX_OUTPUT_TOKENS));
        Parsed parsed = RequirementParser.parse(ai1.text(), adText);
        if (parsed.requirements().isEmpty()) {
            throw new ApiException(HttpStatus.UNPROCESSABLE_ENTITY, parsed.dropped() > 0
                    ? "Dall'annuncio non sono riuscito a ricavare requisiti verificabili: riprova, oppure il testo dell'annuncio è troppo breve"
                    : "L'annuncio non contiene requisiti riconoscibili: il portale ha solo un testo breve: controlla l'annuncio originale");
        }

        List<RequirementResult> results = Coverage.evaluate(parsed.requirements(), cv.text(), profileText(profiles.get(userId)));
        CvReadability.Report readability = CvReadability.analyze(
                new CvReadability.FileInfo(cv.filename(), cv.contentType(), cv.sizeBytes(), cv.pages()), cv.text());
        Summary summary = Coverage.summarize(results);
        Result result = new Result(results, summary, readability, Suggestions.build(results, readability),
                parsed.dropped(), adText.length());

        String json = JSON.writeValueAsString(result);
        long id = tx.execute(status -> {
            jdbc.update("DELETE FROM cv_evaluations WHERE user_id = ? AND job_ad_id = ? AND cv_document_id = ?", userId, ad.id(), cv.id());
            Long newId = jdbc.queryForObject("""
                    INSERT INTO cv_evaluations (user_id, job_ad_id, cv_document_id, cv_filename, ad_title, ad_company, ad_url,
                                                result_encrypted, must_total, must_covered, nice_total, nice_covered,
                                                read_warn, read_fail, provider, model, prompt_version)
                    VALUES (?, ?, ?, ?, ?, ?, ?, '', ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, userId, ad.id(), cv.id(), cut(cv.filename(), 255), cut(ad.title(), 500), cut(ad.company(), 255),
                    cut(ad.url(), 1000), summary.mustTotal(), summary.mustCovered(),
                    summary.niceTotal(), summary.niceCovered(), readability.warn(), readability.fail(),
                    ai1.provider(), ai1.model(), EvaluationPrompts.VERSION);
            jdbc.update("UPDATE cv_evaluations SET result_encrypted = ? WHERE id = ?",
                    cipher.encryptText(json, ctx(userId, newId)), newId);
            return newId;
        });
        log.info("Valutazione CV creata: utente {}, valutazione {}, annuncio {}, requisiti {}, in cache: {}",
                userId, id, ad.id(), results.size(), ai1.cached());
        Evaluation saved = get(userId, id);
        return new Evaluation(saved.id(), saved.adId(), saved.adTitle(), saved.adCompany(), saved.adUrl(), saved.cvFilename(),
                saved.mustTotal(), saved.mustCovered(), saved.niceTotal(), saved.niceCovered(), saved.readWarn(), saved.readFail(),
                saved.createdAt(), saved.provider(), saved.model(), saved.result(), ai1.cached());
    }

    // ---------- lettura ----------

    public List<Evaluation> list(long userId, Long adId) {
        String sql = SELECT + " WHERE user_id = ?" + (adId != null ? " AND job_ad_id = ?" : "") + " ORDER BY created_at DESC, id DESC";
        return adId != null ? jdbc.query(sql, MAPPER, userId, adId) : jdbc.query(sql, MAPPER, userId);
    }

    public Evaluation get(long userId, long id) {
        List<Evaluation> rows = jdbc.query(SELECT + " WHERE user_id = ? AND id = ?", MAPPER, userId, id);
        if (rows.isEmpty()) throw ApiException.notFound("Valutazione non trovata");
        Evaluation e = rows.get(0);
        String enc = jdbc.queryForObject("SELECT result_encrypted FROM cv_evaluations WHERE id = ?", String.class, id);
        try {
            Result result = JSON.readValue(cipher.decryptText(enc, ctx(userId, id)), Result.class);
            return new Evaluation(e.id(), e.adId(), e.adTitle(), e.adCompany(), e.adUrl(), e.cvFilename(), e.mustTotal(),
                    e.mustCovered(), e.niceTotal(), e.niceCovered(), e.readWarn(), e.readFail(), e.createdAt(), e.provider(),
                    e.model(), result, false);
        } catch (IllegalStateException | tools.jackson.core.JacksonException ex) {
            log.error("Valutazione {} non leggibile: chiave di cifratura cambiata o dato alterato", id);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Questa valutazione non è più leggibile: eliminala e creane una nuova");
        }
    }

    public void delete(long userId, long id) {
        if (jdbc.update("DELETE FROM cv_evaluations WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("Valutazione non trovata");
        }
    }

    // ---------- interni ----------

    private static final String SELECT = """
            SELECT id, job_ad_id, ad_title, ad_company, ad_url, cv_filename, must_total, must_covered, nice_total, nice_covered,
                   read_warn, read_fail, created_at, provider, model
            FROM cv_evaluations""";

    private static final RowMapper<Evaluation> MAPPER = (rs, i) -> new Evaluation(rs.getLong("id"), (Long) rs.getObject("job_ad_id"),
            rs.getString("ad_title"), rs.getString("ad_company"), rs.getString("ad_url"), rs.getString("cv_filename"),
            rs.getInt("must_total"), rs.getInt("must_covered"), rs.getInt("nice_total"), rs.getInt("nice_covered"),
            rs.getInt("read_warn"), rs.getInt("read_fail"), rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getString("provider"), rs.getString("model"), null, false);

    /** Contesto autenticato della cifratura: un risultato copiato nella riga di un altro utente non si decifra. */
    static String ctx(long userId, long evaluationId) {
        return "eval:" + userId + ":" + evaluationId;
    }

    /** Il profilo come testo in cui cercare i requisiti (resta nel portale: non viene inviato a nessuno). */
    static String profileText(Profile p) {
        List<String> rows = new ArrayList<>();
        if (has(p.headline())) rows.add(p.headline());
        if (has(p.summary())) rows.add(p.summary());
        if (has(p.experience())) rows.add(p.experience());
        if (p.skills() != null && !p.skills().isEmpty()) rows.add(String.join(", ", com.jobfinder.candidate.SkillTerms.allTerms(p.skills())));
        if (p.languages() != null && !p.languages().isEmpty()) rows.add(String.join(", ", p.languages()));
        String text = String.join("\n", rows);
        return text.length() > MAX_PROFILE_CHARS ? text.substring(0, MAX_PROFILE_CHARS) : text;
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    private static String cut(String s, int max) {
        return s == null ? null : (s.length() <= max ? s : s.substring(0, max));
    }

    private int count(String sql, Object... args) {
        try {
            Integer n = jdbc.queryForObject(sql, Integer.class, args);
            return n == null ? 0 : n;
        } catch (EmptyResultDataAccessException e) {
            return 0;
        }
    }
}
