package com.jobfinder.cvtailor;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.ai.AiDocument;
import com.jobfinder.ai.AiRequest;
import com.jobfinder.ai.AiResult;
import com.jobfinder.ai.AiService;
import com.jobfinder.candidate.CandidateProfileService;
import com.jobfinder.candidate.CvService;
import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import com.jobfinder.letters.LetterPrompts;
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
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Versioni del CV adattate a un annuncio o alle indicazioni dell'utente. L'IA riordina e riformula quello che c'è già nel CV
 * e nel profilo: non deve aggiungere fatti, e il portale segnala i numeri comparsi dal nulla. Una sola chiamata all'IA per
 * versione; il testo è cifrato nel database. L'IA scrive soltanto un testo: nessuna risposta del modello fa partire azioni.
 */
@Service
public class CvVersionService {

    private static final Logger log = LoggerFactory.getLogger(CvVersionService.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    static final int MAX_VERSIONS_PER_USER = 50;
    static final int MAX_CONTENT_CHARS = 20_000;
    static final int MAX_NOTES_CHARS = 500;
    static final int MAX_TITLE_CHARS = 120;

    /** adId facoltativo (senza annuncio servono le indicazioni); language it|en; title facoltativo. */
    public record GenerateRequest(Long adId, String language, String notes, String title) {}

    /** Versione a mano: se {@code content} è vuoto si parte dal CV corrente (o dal profilo). */
    public record CreateRequest(String title, String content, Long adId) {}

    public record Report(List<String> changes, List<String> gaps, List<String> warnings) {}

    /** In elenco {@code content} e {@code report} sono null; {@code cached} è true solo subito dopo la generazione. */
    public record Version(long id, Long adId, String adTitle, String adCompany, String adUrl, String title, String language,
                          String source, boolean edited, LocalDateTime createdAt, LocalDateTime updatedAt, String provider,
                          String model, String content, Report report, boolean cached) {}

    /** File pronto da scaricare. */
    public record Export(byte[] bytes, String filename, String mediaType) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SecretCipher cipher;
    private final AiService ai;
    private final AdSearchService ads;
    private final CvService cvs;
    private final CandidateProfileService profiles;
    private final UserRepository users;

    public CvVersionService(JdbcTemplate jdbc, TransactionTemplate tx, SecretCipher cipher, AiService ai, AdSearchService ads,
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

    // ---------- generazione con l'IA ----------

    public Version generate(String username, GenerateRequest req) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
        long userId = user.getId();
        if (req == null) throw ApiException.badRequest("Richiesta vuota");
        String language = req.language() == null || req.language().isBlank() ? "it" : req.language().trim().toLowerCase();
        if (!LetterPrompts.LANGUAGES.containsKey(language)) throw ApiException.badRequest("Lingua non supportata");
        String notes = TextCleaner.line(req.notes());
        if (notes.length() > MAX_NOTES_CHARS) {
            throw ApiException.badRequest("Le indicazioni sono troppo lunghe (massimo " + MAX_NOTES_CHARS + " caratteri)");
        }
        if (req.adId() == null && notes.isBlank()) {
            throw ApiException.badRequest("Indica un annuncio oppure scrivi che cosa vuoi mettere in evidenza");
        }
        AdItem ad = req.adId() == null ? null : ads.get(username, req.adId());   // 404 se non è tra gli annunci dell'utente
        checkLimit(userId);

        Optional<CvService.CurrentCv> cv = cvs.current(userId);
        String cvText = cv.map(c -> LetterPrompts.truncate(c.text(), LetterPrompts.MAX_CV_CHARS)).orElse("");
        String profileText = LetterPrompts.profileText(profiles.get(userId));
        if (cvText.isBlank() && profileText.isBlank()) {
            throw ApiException.badRequest("Carica un CV o compila il profilo candidato prima di adattarlo");
        }

        List<AiDocument> docs = new ArrayList<>();
        if (ad != null) {
            List<String> fullRows = jdbc.query("SELECT left(description_full, ?) FROM job_ads WHERE id = ?",
                    (rs, i) -> rs.getString(1), LetterPrompts.MAX_DESCRIPTION_CHARS, ad.id());
            docs.add(new AiDocument("annuncio", LetterPrompts.adText(ad, fullRows.isEmpty() ? null : fullRows.get(0))));
        }
        if (!cvText.isBlank()) docs.add(new AiDocument("cv", cvText));
        if (!profileText.isBlank()) docs.add(new AiDocument("profilo", profileText));

        int variant = ad == null
                ? count("SELECT COUNT(*) FROM cv_versions WHERE user_id = ? AND job_ad_id IS NULL AND source = 'AI'", userId) + 1
                : count("SELECT COUNT(*) FROM cv_versions WHERE user_id = ? AND job_ad_id = ? AND source = 'AI'", userId, ad.id()) + 1;
        AiRequest request = new AiRequest(CvTailorPrompts.PURPOSE, CvTailorPrompts.VERSION, CvTailorPrompts.instructions(language),
                docs, CvTailorPrompts.task(ad != null, ad == null ? null : ad.company(), notes, variant),
                CvTailorPrompts.MAX_OUTPUT_TOKENS);
        AiResult result = ai.run(userId, request);

        CvTailorParser.Parsed parsed;
        try {
            parsed = CvTailorParser.parse(result.text(), MAX_CONTENT_CHARS);
        } catch (ApiException e) {
            ai.forget(userId, request);   // la risposta inutilizzabile non deve restare in cache
            throw e;
        }
        List<String> warnings = FactCheck.newNumbers(parsed.cv(), cvText, profileText, notes);
        Report report = new Report(parsed.changes(), parsed.gaps(), warnings);

        String title = cut(TextCleaner.line(req.title()), MAX_TITLE_CHARS);
        if (title.isEmpty()) title = defaultTitle(ad);
        Long cvId = cv.map(CvService.CurrentCv::id).orElse(null);
        String finalTitle = title;
        long id = tx.execute(status -> insert(userId, ad, cvId, finalTitle, language, "AI", parsed.cv(), report,
                result.provider(), result.model(), CvTailorPrompts.VERSION));
        log.info("CV adattato: utente {}, versione {}, annuncio {}, in cache: {}, numeri da controllare: {}", userId, id,
                ad == null ? null : ad.id(), result.cached(), warnings.size());
        Version saved = get(userId, id);
        return withCached(saved, result.cached());
    }

    // ---------- versione a mano ----------

    public Version create(String username, CreateRequest req) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
        long userId = user.getId();
        if (req == null) throw ApiException.badRequest("Richiesta vuota");
        checkLimit(userId);
        AdItem ad = req.adId() == null ? null : ads.get(username, req.adId());

        String content = CvText.normalize(req.content());
        Long cvId = null;
        if (content.isBlank()) {
            Optional<CvService.CurrentCv> cv = cvs.current(userId);
            if (cv.isPresent() && !cv.get().text().isBlank()) {
                content = CvText.normalize(LetterPrompts.truncate(cv.get().text(), MAX_CONTENT_CHARS));
                cvId = cv.get().id();
            } else {
                content = CvText.normalize(LetterPrompts.profileText(profiles.get(userId)));
            }
        }
        if (content.isBlank()) {
            throw ApiException.badRequest("Scrivi il testo, oppure carica un CV o compila il profilo per partire da quello");
        }
        if (content.length() > MAX_CONTENT_CHARS) {
            throw ApiException.badRequest("Il testo è troppo lungo (massimo " + MAX_CONTENT_CHARS + " caratteri)");
        }
        String title = cut(TextCleaner.line(req.title()), MAX_TITLE_CHARS);
        if (title.isEmpty()) title = defaultTitle(ad);
        String finalContent = content;
        String finalTitle = title;
        Long finalCvId = cvId;
        long id = tx.execute(status -> insert(userId, ad, finalCvId, finalTitle, null, "MANUAL", finalContent, null, null, null, null));
        return get(userId, id);
    }

    // ---------- lettura, modifica, eliminazione ----------

    public List<Version> list(long userId, Long adId) {
        String sql = SELECT + " WHERE user_id = ?" + (adId != null ? " AND job_ad_id = ?" : "") + " ORDER BY created_at DESC, id DESC";
        return adId != null ? jdbc.query(sql, MAPPER, userId, adId) : jdbc.query(sql, MAPPER, userId);
    }

    public Version get(long userId, long id) {
        List<Version> rows = jdbc.query(SELECT + " WHERE user_id = ? AND id = ?", MAPPER, userId, id);
        if (rows.isEmpty()) throw ApiException.notFound("Versione non trovata");
        Version v = rows.get(0);
        Object[] enc = jdbc.queryForObject("SELECT content_encrypted, report_encrypted FROM cv_versions WHERE id = ?",
                (rs, i) -> new Object[]{rs.getString(1), rs.getString(2)}, id);
        try {
            String content = cipher.decryptText((String) enc[0], ctx(userId, id));
            Report report = enc[1] == null ? null : readReport(cipher.decryptText((String) enc[1], reportCtx(userId, id)));
            return new Version(v.id(), v.adId(), v.adTitle(), v.adCompany(), v.adUrl(), v.title(), v.language(), v.source(), v.edited(),
                    v.createdAt(), v.updatedAt(), v.provider(), v.model(), content, report, false);
        } catch (IllegalStateException e) {
            log.error("Versione di CV {} non decifrabile: chiave di cifratura cambiata o dato alterato", id);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Questa versione non è più leggibile: eliminala e creane una nuova");
        }
    }

    public Version update(long userId, long id, String title, String content) {
        String text = CvText.normalize(content);
        if (text.isBlank()) throw ApiException.badRequest("Il CV non può essere vuoto");
        if (text.length() > MAX_CONTENT_CHARS) {
            throw ApiException.badRequest("Il testo è troppo lungo (massimo " + MAX_CONTENT_CHARS + " caratteri)");
        }
        Version current = get(userId, id);   // 404 se non è dell'utente
        String newTitle = title == null ? current.title() : cut(TextCleaner.line(title), MAX_TITLE_CHARS);
        if (newTitle.isEmpty()) throw ApiException.badRequest("Il titolo non può essere vuoto");
        boolean changed = !text.equals(current.content());
        jdbc.update("UPDATE cv_versions SET title = ?, content_encrypted = ?, edited = edited OR ?, updated_at = NOW() WHERE id = ? AND user_id = ?",
                newTitle, cipher.encryptText(text, ctx(userId, id)), changed && "AI".equals(current.source()), id, userId);
        return get(userId, id);
    }

    public void delete(long userId, long id) {
        if (jdbc.update("DELETE FROM cv_versions WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("Versione non trovata");
        }
    }

    // ---------- esportazione ----------

    public Export export(long userId, long id, String format) {
        String f = format == null ? "" : format.trim().toLowerCase();
        if (!f.equals("docx") && !f.equals("pdf")) throw ApiException.badRequest("Formato non valido: usa docx o pdf");
        Version v = get(userId, id);
        String name = fileName(v.title());
        if (f.equals("docx")) {
            return new Export(CvExporter.toDocx(v.title(), v.content()), name + ".docx",
                    "application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        }
        return new Export(CvExporter.toPdf(v.title(), v.content()), name + ".pdf", "application/pdf");
    }

    /** Nome del file: lettere, cifre, spazi e trattini; niente altro. */
    static String fileName(String title) {
        String base = TextCleaner.line(title).replaceAll("[^\\p{L}\\p{N} ._-]", " ").replaceAll("\\s+", " ").strip();
        if (base.length() > 80) base = base.substring(0, 80).strip();
        base = base.replaceAll("[ .]+$", "");   // niente punti o spazi in coda: «S.r.l.» + «.docx» farebbe «..docx»
        return base.isEmpty() ? "CV" : base;
    }

    // ---------- interni ----------

    private long insert(long userId, AdItem ad, Long cvId, String title, String language, String source, String content, Report report,
                        String provider, String model, String promptVersion) {
        Long id = jdbc.queryForObject("""
                INSERT INTO cv_versions (user_id, job_ad_id, cv_document_id, title, language, source, content_encrypted, provider, model,
                                         prompt_version, ad_title, ad_company, ad_url)
                VALUES (?, ?, ?, ?, ?, ?, '', ?, ?, ?, ?, ?, ?) RETURNING id
                """, Long.class, userId, ad == null ? null : ad.id(), cvId, title, language, source, provider, model, promptVersion,
                ad == null ? null : cut(ad.title(), 500), ad == null ? null : cut(ad.company(), 255), ad == null ? null : cut(ad.url(), 1000));
        jdbc.update("UPDATE cv_versions SET content_encrypted = ?, report_encrypted = ? WHERE id = ?",
                cipher.encryptText(content, ctx(userId, id)),
                report == null ? null : cipher.encryptText(writeReport(report), reportCtx(userId, id)), id);
        return id;
    }

    private static Version withCached(Version v, boolean cached) {
        return new Version(v.id(), v.adId(), v.adTitle(), v.adCompany(), v.adUrl(), v.title(), v.language(), v.source(), v.edited(),
                v.createdAt(), v.updatedAt(), v.provider(), v.model(), v.content(), v.report(), cached);
    }

    private void checkLimit(long userId) {
        if (count("SELECT COUNT(*) FROM cv_versions WHERE user_id = ?", userId) >= MAX_VERSIONS_PER_USER) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Hai raggiunto il massimo di " + MAX_VERSIONS_PER_USER + " versioni: eliminane qualcuna");
        }
    }

    private static String defaultTitle(AdItem ad) {
        if (ad == null) return "CV adattato";
        String base = (ad.title() == null ? "" : TextCleaner.line(ad.title())) + (ad.company() == null || ad.company().isBlank() ? "" : " - " + TextCleaner.line(ad.company()));
        base = base.strip();
        return cut(base.isEmpty() ? "CV adattato" : "CV per " + base, MAX_TITLE_CHARS);
    }

    private static final String SELECT = """
            SELECT id, job_ad_id, title, language, source, edited, created_at, updated_at, provider, model, ad_title, ad_company, ad_url
            FROM cv_versions""";

    private static final RowMapper<Version> MAPPER = (rs, i) -> new Version(rs.getLong("id"), (Long) rs.getObject("job_ad_id"),
            rs.getString("ad_title"), rs.getString("ad_company"), rs.getString("ad_url"), rs.getString("title"),
            rs.getString("language"), rs.getString("source"), rs.getBoolean("edited"), rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("updated_at").toLocalDateTime(), rs.getString("provider"), rs.getString("model"), null, null, false);

    /** Contesto autenticato della cifratura: una versione copiata nella riga di un altro utente non si decifra. */
    static String ctx(long userId, long id) {
        return "cvversion:" + userId + ":" + id;
    }

    static String reportCtx(long userId, long id) {
        return "cvreport:" + userId + ":" + id;
    }

    private static String writeReport(Report r) {
        try {
            return JSON.writeValueAsString(r);
        } catch (RuntimeException e) {
            throw new IllegalStateException(e);
        }
    }

    private static Report readReport(String json) {
        try {
            JsonNode n = JSON.readTree(json);
            return new Report(strings(n.path("changes")), strings(n.path("gaps")), strings(n.path("warnings")));
        } catch (RuntimeException e) {
            return new Report(List.of(), List.of(), List.of());
        }
    }

    private static List<String> strings(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (node.isArray()) for (JsonNode n : node) out.add(n.asString(""));
        return out;
    }

    private static String cut(String s, int max) {
        return s == null ? null : (s.length() <= max ? s : s.substring(0, max).strip());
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
