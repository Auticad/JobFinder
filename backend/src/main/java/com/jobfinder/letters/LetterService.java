package com.jobfinder.letters;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.ai.AiDocument;
import com.jobfinder.ai.AiRequest;
import com.jobfinder.ai.AiResult;
import com.jobfinder.ai.AiService;
import com.jobfinder.candidate.CandidateProfileService;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import com.jobfinder.candidate.CvService;
import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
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

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Lettere di presentazione: generazione con l'IA a partire dall'annuncio, dal CV corrente e dal profilo,
 * modifica a mano, elenco ed eliminazione. Il testo è cifrato nel database con il contesto utente + lettera.
 * L'IA scrive soltanto un testo: nessuna risposta del modello fa partire azioni (invii, candidature).
 */
@Service
public class LetterService {

    private static final Logger log = LoggerFactory.getLogger(LetterService.class);

    static final int MAX_LETTERS_PER_USER = 200;
    static final int MAX_CONTENT_CHARS = 8000;
    static final int MAX_NOTES_CHARS = 500;
    static final int MAX_OUTPUT_TOKENS = 1200;

    /** adId: annuncio; language: it|en; tone: FORMAL|DIRECT|WARM; notes: indicazioni facoltative dell'utente;
     *  kind: COVER (predefinito) | FOLLOW_UP | THANK_YOU. */
    public record GenerateRequest(Long adId, String language, String tone, String notes, String kind) {
        public GenerateRequest(Long adId, String language, String tone, String notes) {
            this(adId, language, tone, notes, null);
        }
    }

    /** Una lettera. In elenco {@code content} è null; {@code cached} è true solo subito dopo la generazione. */
    public record Letter(long id, Long adId, String adTitle, String adCompany, String adUrl, String language, String tone,
                         String kind, boolean edited, LocalDateTime createdAt, LocalDateTime updatedAt, String provider, String model,
                         boolean fromCv, String content, boolean cached) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final SecretCipher cipher;
    private final AiService ai;
    private final AdSearchService ads;
    private final CvService cvs;
    private final CandidateProfileService profiles;
    private final UserRepository users;

    public LetterService(JdbcTemplate jdbc, TransactionTemplate tx, SecretCipher cipher, AiService ai, AdSearchService ads,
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

    // ---------- generazione ----------

    public Letter generate(String username, GenerateRequest req) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
        long userId = user.getId();
        if (req == null || req.adId() == null) throw ApiException.badRequest("Indica l'annuncio");
        String language = req.language() == null || req.language().isBlank() ? "it" : req.language().trim().toLowerCase();
        if (!LetterPrompts.LANGUAGES.containsKey(language)) throw ApiException.badRequest("Lingua non supportata");
        String tone = req.tone() == null || req.tone().isBlank() ? "FORMAL" : req.tone().trim().toUpperCase();
        if (!LetterPrompts.TONES.containsKey(tone)) throw ApiException.badRequest("Tono non valido");
        String kind = req.kind() == null || req.kind().isBlank() ? LetterPrompts.COVER : req.kind().trim().toUpperCase();
        if (!LetterPrompts.KINDS.contains(kind)) throw ApiException.badRequest("Tipo di testo non valido");
        String notes = TextCleaner.line(req.notes());
        if (notes.length() > MAX_NOTES_CHARS) {
            throw ApiException.badRequest("Le indicazioni sono troppo lunghe (massimo " + MAX_NOTES_CHARS + " caratteri)");
        }

        AdItem ad = ads.get(username, req.adId());   // 404 se l'annuncio non è tra quelli dell'utente
        if (count("SELECT COUNT(*) FROM generated_letters WHERE user_id = ?", userId) >= MAX_LETTERS_PER_USER) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Hai raggiunto il massimo di " + MAX_LETTERS_PER_USER + " lettere: eliminane qualcuna");
        }

        Optional<CvService.CurrentCv> cv = cvs.current(userId);
        String profileText = LetterPrompts.profileText(profiles.get(userId));
        if (cv.isEmpty() && profileText.isBlank()) {
            throw ApiException.badRequest("Carica un CV o compila il profilo candidato prima di generare una lettera");
        }

        List<AiDocument> docs = new ArrayList<>();
        // descrizione completa se il portale l'ha raccolta (come per la valutazione del CV), altrimenti l'estratto
        List<String> fullRows = jdbc.query("SELECT left(description_full, ?) FROM job_ads WHERE id = ?",
                (rs, i) -> rs.getString(1), LetterPrompts.MAX_DESCRIPTION_CHARS, ad.id());
        String fullDescription = fullRows.isEmpty() ? null : fullRows.get(0);
        docs.add(new AiDocument("annuncio", LetterPrompts.adText(ad, fullDescription)));
        cv.ifPresent(c -> docs.add(new AiDocument("cv", LetterPrompts.truncate(c.text(), LetterPrompts.MAX_CV_CHARS))));
        if (!profileText.isBlank()) docs.add(new AiDocument("profilo", profileText));

        int variant = count("SELECT COUNT(*) FROM generated_letters WHERE user_id = ? AND job_ad_id = ? AND kind = ?",
                userId, ad.id(), kind) + 1;
        AiResult result = ai.run(userId, new AiRequest("LETTER", LetterPrompts.version(kind),
                LetterPrompts.instructions(kind, language, tone), docs, LetterPrompts.task(kind, ad.company(), notes, variant),
                MAX_OUTPUT_TOKENS));

        String text = finish(result.text(), displayName(user));
        if (text.isBlank()) throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA non ha prodotto una lettera: riprova");

        Long cvId = cv.map(CvService.CurrentCv::id).orElse(null);
        long id = tx.execute(status -> {
            Long newId = jdbc.queryForObject("""
                    INSERT INTO generated_letters (user_id, job_ad_id, cv_document_id, content_encrypted, provider, model,
                                                   prompt_version, ad_title, ad_company, ad_url, language, tone, kind)
                    VALUES (?, ?, ?, '', ?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, userId, ad.id(), cvId, result.provider(), result.model(), LetterPrompts.version(kind),
                    cut(ad.title(), 500), cut(ad.company(), 255), cut(ad.url(), 1000), language, tone, kind);
            jdbc.update("UPDATE generated_letters SET content_encrypted = ? WHERE id = ?",
                    cipher.encryptText(text, ctx(userId, newId)), newId);
            return newId;
        });
        log.info("Lettera generata: utente {}, lettera {}, annuncio {}, in cache: {}", userId, id, ad.id(), result.cached());
        Letter saved = get(userId, id);
        return new Letter(saved.id(), saved.adId(), saved.adTitle(), saved.adCompany(), saved.adUrl(), saved.language(),
                saved.tone(), saved.kind(), saved.edited(), saved.createdAt(), saved.updatedAt(), saved.provider(), saved.model(),
                saved.fromCv(), saved.content(), result.cached());
    }

    // ---------- lettura e modifica ----------

    public List<Letter> list(long userId, Long adId) {
        String sql = SELECT + " WHERE user_id = ?" + (adId != null ? " AND job_ad_id = ?" : "") + " ORDER BY created_at DESC, id DESC";
        return adId != null ? jdbc.query(sql, MAPPER, userId, adId) : jdbc.query(sql, MAPPER, userId);
    }

    public Letter get(long userId, long id) {
        List<Letter> rows = jdbc.query(SELECT + " WHERE user_id = ? AND id = ?", MAPPER, userId, id);
        if (rows.isEmpty()) throw ApiException.notFound("Lettera non trovata");
        Letter l = rows.get(0);
        String enc = jdbc.queryForObject("SELECT content_encrypted FROM generated_letters WHERE id = ?", String.class, id);
        try {
            String content = cipher.decryptText(enc, ctx(userId, id));
            return new Letter(l.id(), l.adId(), l.adTitle(), l.adCompany(), l.adUrl(), l.language(), l.tone(), l.kind(), l.edited(),
                    l.createdAt(), l.updatedAt(), l.provider(), l.model(), l.fromCv(), content, false);
        } catch (IllegalStateException e) {
            log.error("Lettera {} non decifrabile: chiave di cifratura cambiata o dato alterato", id);
            throw new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                    "Questa lettera non è più leggibile: eliminala e generane una nuova");
        }
    }

    public Letter update(long userId, long id, String content) {
        String text = TextCleaner.multiline(content);
        if (text.isBlank()) throw ApiException.badRequest("La lettera non può essere vuota");
        if (text.length() > MAX_CONTENT_CHARS) {
            throw ApiException.badRequest("La lettera è troppo lunga (massimo " + MAX_CONTENT_CHARS + " caratteri)");
        }
        get(userId, id);   // 404 se non è dell'utente
        jdbc.update("UPDATE generated_letters SET content_encrypted = ?, edited = TRUE, updated_at = NOW() WHERE id = ? AND user_id = ?",
                cipher.encryptText(text, ctx(userId, id)), id, userId);
        return get(userId, id);
    }

    public void delete(long userId, long id) {
        if (jdbc.update("DELETE FROM generated_letters WHERE id = ? AND user_id = ?", id, userId) == 0) {
            throw ApiException.notFound("Lettera non trovata");
        }
    }

    // ---------- interni ----------

    private static final String SELECT = """
            SELECT id, job_ad_id, ad_title, ad_company, ad_url, language, tone, kind, edited, created_at, updated_at, provider, model,
                   cv_document_id IS NOT NULL AS from_cv
            FROM generated_letters""";

    private static final RowMapper<Letter> MAPPER = (rs, i) -> new Letter(rs.getLong("id"), (Long) rs.getObject("job_ad_id"),
            rs.getString("ad_title"), rs.getString("ad_company"), rs.getString("ad_url"), rs.getString("language"),
            rs.getString("tone"), rs.getString("kind"), rs.getBoolean("edited"), rs.getTimestamp("created_at").toLocalDateTime(),
            rs.getTimestamp("updated_at").toLocalDateTime(), rs.getString("provider"), rs.getString("model"),
            rs.getBoolean("from_cv"), null, false);

    /** Contesto autenticato della cifratura: una lettera copiata nella riga di un altro utente non si decifra. */
    static String ctx(long userId, long letterId) {
        return "letter:" + userId + ":" + letterId;
    }

    /**
     * Ripulisce la risposta del modello: niente recinti di codice, caratteri invisibili o spazi di troppo;
     * la riga segnaposto diventa il nome dell'utente (che non viene mai inviato al servizio di IA).
     */
    static String finish(String raw, String name) {
        String t = TextCleaner.multiline(raw == null ? "" : raw);
        if (t.startsWith("```")) {
            t = t.replaceFirst("^```[a-zA-Z]*\\n?", "");
            t = t.replaceFirst("\\n?```\\s*$", "");
        }
        t = t.replace(LetterPrompts.NAME_PLACEHOLDER, name).strip();
        return t.length() > MAX_CONTENT_CHARS ? t.substring(0, MAX_CONTENT_CHARS).strip() : t;
    }

    private static String displayName(User u) {
        String full = (nz(u.getFirstName()) + " " + nz(u.getLastName())).strip();
        return full.isEmpty() ? "[Nome e cognome]" : TextCleaner.line(full);
    }

    private static String nz(String s) {
        return s == null ? "" : s;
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
