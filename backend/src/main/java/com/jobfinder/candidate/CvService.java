package com.jobfinder.candidate;

import com.jobfinder.common.ApiException;
import com.jobfinder.settings.SecretCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * CV dell'utente: un CV corrente più lo storico delle versioni precedenti.
 * Il file e il testo estratto sono cifrati (AES-256-GCM, legati all'utente e alla riga); nel log non finisce mai
 * contenuto né nome del file. Ogni lettura e scrittura filtra per utente: un id altrui risponde "non trovato".
 */
@Service
public class CvService {

    private static final Logger log = LoggerFactory.getLogger(CvService.class);

    public static final int MAX_BYTES = 5 * 1024 * 1024;
    public static final int MAX_CVS_PER_USER = 10;
    static final int UPLOADS_PER_WINDOW = 10;
    static final Duration UPLOAD_WINDOW = Duration.ofMinutes(10);

    public record CvInfo(long id, String filename, String contentType, String type, int sizeBytes,
                         LocalDateTime createdAt, boolean current) {}

    public record UploadResult(CvInfo cv, boolean duplicate, int textChars, boolean truncated) {}

    public record CvFile(String filename, String contentType, byte[] content) {}

    private final JdbcTemplate jdbc;
    private final SecretCipher cipher;
    private final CvTextExtractor extractor;
    private final TransactionTemplate tx;
    private final CandidateDataService data;
    private final Map<Long, Deque<Instant>> uploads = new ConcurrentHashMap<>();

    public CvService(JdbcTemplate jdbc, SecretCipher cipher, CvTextExtractor extractor, TransactionTemplate tx,
                     CandidateDataService data) {
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.extractor = extractor;
        this.tx = tx;
        this.data = data;
    }

    // ---------- elenco e lettura ----------

    public List<CvInfo> list(long userId) {
        return jdbc.query("""
                SELECT id, filename, content_type, size_bytes, created_at, is_current
                FROM cv_documents WHERE user_id = ? ORDER BY created_at DESC, id DESC
                """, (rs, i) -> info(rs.getLong("id"), rs.getString("filename"), rs.getString("content_type"),
                rs.getInt("size_bytes"), rs.getTimestamp("created_at").toLocalDateTime(), rs.getBoolean("is_current")), userId);
    }

    /** Testo del CV (per anteprima e, nelle fasi successive, per le valutazioni). */
    public String text(long userId, long id) {
        String enc = one("SELECT text_encrypted FROM cv_documents WHERE id = ? AND user_id = ?", String.class, id, userId);
        if (enc == null) return "";
        try {
            return cipher.decryptText(enc, ctx(userId, id, "text"));
        } catch (IllegalStateException e) {
            throw unreadable(id);
        }
    }

    /** Testo del CV corrente, se c'è. */
    public Optional<String> currentText(long userId) {
        List<Long> ids = jdbc.queryForList(
                "SELECT id FROM cv_documents WHERE user_id = ? AND is_current ORDER BY created_at DESC LIMIT 1",
                Long.class, userId);
        return ids.isEmpty() ? Optional.empty() : Optional.of(text(userId, ids.get(0)));
    }

    /** CV corrente con il suo testo: l'id serve a ricordare da quale CV è nata una lettera. */
    public record CurrentCv(long id, String filename, String text) {}

    public Optional<CurrentCv> current(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, filename FROM cv_documents WHERE user_id = ? AND is_current ORDER BY created_at DESC LIMIT 1", userId);
        if (rows.isEmpty()) return Optional.empty();
        long id = ((Number) rows.get(0).get("id")).longValue();
        return Optional.of(new CurrentCv(id, (String) rows.get(0).get("filename"), text(userId, id)));
    }

    /** CV corrente con i dati che servono ai controlli di leggibilità (tipo, peso, pagine del PDF, testo). */
    public record CurrentCvDetails(long id, String filename, String contentType, int sizeBytes, Integer pages, String text) {}

    public Optional<CurrentCvDetails> currentDetails(long userId) {
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT id, filename, content_type, size_bytes FROM cv_documents WHERE user_id = ? AND is_current ORDER BY created_at DESC LIMIT 1", userId);
        if (rows.isEmpty()) return Optional.empty();
        long id = ((Number) rows.get(0).get("id")).longValue();
        String contentType = (String) rows.get(0).get("content_type");
        Integer pages = null;
        if (CvTextExtractor.Kind.PDF.contentType.equals(contentType)) {
            pages = CvTextExtractor.pageCount(file(userId, id).content());
        }
        return Optional.of(new CurrentCvDetails(id, (String) rows.get(0).get("filename"), contentType,
                ((Number) rows.get(0).get("size_bytes")).intValue(), pages, text(userId, id)));
    }

    public CvFile file(long userId, long id) {
        Map<String, Object> row;
        try {
            row = jdbc.queryForMap("SELECT filename, content_type, content_encrypted FROM cv_documents WHERE id = ? AND user_id = ?",
                    id, userId);
        } catch (EmptyResultDataAccessException e) {
            throw ApiException.notFound("CV non trovato");
        }
        byte[] content;
        try {
            content = cipher.decryptBytes((byte[]) row.get("content_encrypted"), ctx(userId, id, "file"));
        } catch (IllegalStateException e) {
            throw unreadable(id);
        }
        return new CvFile((String) row.get("filename"), (String) row.get("content_type"), content);
    }

    // ---------- caricamento ----------

    public UploadResult upload(long userId, String originalName, byte[] bytes) {
        if (bytes == null || bytes.length == 0) throw ApiException.badRequest("Il file è vuoto");
        if (bytes.length > MAX_BYTES) {
            throw new ApiException(HttpStatus.PAYLOAD_TOO_LARGE, "File troppo grande: il massimo è 5 MB");
        }
        String sha = sha256(bytes);

        // lo stesso file già caricato non si duplica: torna ad essere quello corrente
        Optional<Long> same = idBySha(userId, sha);
        if (same.isPresent()) return markCurrent(userId, same.get(), true);

        checkRate(userId);
        long count = jdbc.queryForObject("SELECT COUNT(*) FROM cv_documents WHERE user_id = ?", Long.class, userId);
        if (count >= MAX_CVS_PER_USER) {
            throw new ApiException(HttpStatus.CONFLICT,
                    "Hai già " + MAX_CVS_PER_USER + " CV salvati: eliminane uno prima di caricarne un altro");
        }

        CvTextExtractor.Extracted ex = extractor.extract(bytes);
        String name = safeName(originalName, ex.kind());

        long id;
        try {
            id = tx.execute(status -> {
                jdbc.update("UPDATE cv_documents SET is_current = FALSE WHERE user_id = ?", userId);
                long newId = jdbc.queryForObject("""
                        INSERT INTO cv_documents (user_id, filename, content_type, size_bytes, sha256,
                                                  content_encrypted, text_encrypted, parse_status, is_current)
                        VALUES (?, ?, ?, ?, ?, ?, ?, 'OK', TRUE) RETURNING id
                        """, Long.class, userId, name, ex.kind().contentType, bytes.length, sha,
                        new byte[0], null);
                // l'id entra nel contesto di cifratura: si cifra dopo aver ottenuto l'id, nella stessa transazione
                jdbc.update("UPDATE cv_documents SET content_encrypted = ?, text_encrypted = ? WHERE id = ?",
                        cipher.encryptBytes(bytes, ctx(userId, newId, "file")),
                        cipher.encryptText(ex.text(), ctx(userId, newId, "text")), newId);
                return newId;
            });
        } catch (DuplicateKeyException e) {
            // due caricamenti identici in contemporanea: vince il primo
            return markCurrent(userId, idBySha(userId, sha).orElseThrow(), true);
        }
        // le risposte dell'IA in cache potevano riguardare il CV precedente
        data.clearAiCache(userId);
        log.info("CV caricato: utente {}, tipo {}, {} byte", userId, ex.kind(), bytes.length);
        CvInfo info = list(userId).stream().filter(c -> c.id() == id).findFirst().orElseThrow();
        return new UploadResult(info, false, ex.text().length(), ex.truncated());
    }

    public UploadResult setCurrent(long userId, long id) {
        if (!exists(userId, id)) throw ApiException.notFound("CV non trovato");
        data.clearAiCache(userId);
        return markCurrent(userId, id, false);
    }

    private UploadResult markCurrent(long userId, long id, boolean duplicate) {
        tx.executeWithoutResult(s -> {
            jdbc.update("UPDATE cv_documents SET is_current = (id = ?) WHERE user_id = ?", id, userId);
        });
        CvInfo info = list(userId).stream().filter(c -> c.id() == id).findFirst().orElseThrow();
        String text = text(userId, id);
        return new UploadResult(info, duplicate, text.length(), text.length() >= CvTextExtractor.MAX_TEXT_CHARS);
    }

    // ---------- eliminazione ----------

    public void delete(long userId, long id) {
        boolean wasCurrent;
        try {
            wasCurrent = jdbc.queryForObject("SELECT is_current FROM cv_documents WHERE id = ? AND user_id = ?",
                    Boolean.class, id, userId);
        } catch (EmptyResultDataAccessException e) {
            throw ApiException.notFound("CV non trovato");
        }
        tx.executeWithoutResult(s -> {
            jdbc.update("DELETE FROM cv_documents WHERE id = ? AND user_id = ?", id, userId);
            if (wasCurrent) {
                // il più recente rimasto diventa quello corrente
                jdbc.update("""
                        UPDATE cv_documents SET is_current = TRUE WHERE id = (
                            SELECT id FROM cv_documents WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT 1)
                        """, userId);
            }
        });
        data.clearAiCache(userId);
        log.info("CV eliminato: utente {}", userId);
    }

    // ---------- dettagli ----------

    private boolean exists(long userId, long id) {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM cv_documents WHERE id = ? AND user_id = ?",
                Integer.class, id, userId);
        return n != null && n > 0;
    }

    private Optional<Long> idBySha(long userId, String sha) {
        List<Long> ids = jdbc.queryForList("SELECT id FROM cv_documents WHERE user_id = ? AND sha256 = ?", Long.class, userId, sha);
        return ids.isEmpty() ? Optional.empty() : Optional.of(ids.get(0));
    }

    private <T> T one(String sql, Class<T> type, Object... args) {
        List<T> rows = jdbc.queryForList(sql, type, args);
        if (rows.isEmpty()) throw ApiException.notFound("CV non trovato");
        return rows.get(0);
    }

    private static CvInfo info(long id, String filename, String contentType, int size, LocalDateTime created, boolean current) {
        String type = CvTextExtractor.Kind.PDF.contentType.equals(contentType) ? "PDF" : "DOCX";
        return new CvInfo(id, filename, contentType, type, size, created, current);
    }

    /** Decifratura fallita: chiave cambiata o riga alterata. Nessun dettaglio all'utente; l'id basta per cercarla nel log. */
    private static ApiException unreadable(long id) {
        log.error("CV {} non decifrabile: chiave di cifratura cambiata o dato alterato", id);
        return new ApiException(HttpStatus.INTERNAL_SERVER_ERROR,
                "Questo CV non è più leggibile: eliminalo e caricalo di nuovo");
    }

    static String ctx(long userId, long cvId, String part) {
        return "cv:" + userId + ":" + cvId + ":" + part;
    }

    /** Limite ai caricamenti: protegge la CPU dalla lettura ripetuta di file pesanti. */
    private void checkRate(long userId) {
        Deque<Instant> q = uploads.computeIfAbsent(userId, k -> new ArrayDeque<>());
        Instant now = Instant.now();
        synchronized (q) {
            while (!q.isEmpty() && q.peekFirst().isBefore(now.minus(UPLOAD_WINDOW))) q.pollFirst();
            if (q.size() >= UPLOADS_PER_WINDOW) {
                throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "Troppi caricamenti ravvicinati: riprova tra qualche minuto");
            }
            q.addLast(now);
        }
    }

    private static String sha256(byte[] b) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    /** Nome da mostrare: senza percorso, caratteri strani o invisibili, con l'estensione del tipo reale. */
    static String safeName(String original, CvTextExtractor.Kind kind) {
        String n = original == null ? "" : original;
        n = n.substring(Math.max(n.lastIndexOf('/'), n.lastIndexOf('\\')) + 1);
        int dot = n.lastIndexOf('.');
        if (dot > 0) n = n.substring(0, dot);
        n = TextCleaner.line(n).replaceAll("[^\\p{L}\\p{N} ._()\\-]", "_").strip();
        if (n.length() > 100) n = n.substring(0, 100).strip();
        if (n.isEmpty() || n.chars().allMatch(c -> c == '.' || c == '_')) n = "CV";
        return n + "." + kind.extension;
    }
}
