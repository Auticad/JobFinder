package com.jobfinder.candidate;

import com.jobfinder.ai.AiDocument;
import com.jobfinder.ai.AiRequest;
import com.jobfinder.ai.AiResult;
import com.jobfinder.ai.AiService;
import com.jobfinder.common.ApiException;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Bozza del profilo candidato a partire dal CV corrente. È solo una proposta: non viene salvata, la mostra la pagina
 * e l'utente la controlla, la corregge e la salva lui. Le preferenze (ruoli, località, remoto) non sono nel CV e non vengono toccate.
 * Il CV è un testo di terzi: l'IA lo legge come dato e la sua risposta viene solo letta come JSON e ripulita, mai eseguita.
 */
@Service
public class ProfileDraftService {

    static final String VERSION = "profile-draft-v1";
    static final int MAX_CV_CHARS = 30_000;
    static final int MAX_OUTPUT_TOKENS = 2000;

    /** Bozza dei soli campi ricavabili dal CV; {@code cached} è true se la risposta era già in cache (nessuna nuova chiamata). */
    public record Draft(String headline, String summary, String experience, List<String> skills, List<String> languages,
                        Integer yearsExperience, String cvFilename, boolean cached) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final AiService ai;
    private final CvService cvs;

    public ProfileDraftService(AiService ai, CvService cvs) {
        this.ai = ai;
        this.cvs = cvs;
    }

    public Draft draft(long userId) {
        CvService.CurrentCv cv = cvs.current(userId)
                .orElseThrow(() -> ApiException.badRequest("Carica prima un CV: la bozza si ricava da quello corrente"));
        String text = cv.text().length() > MAX_CV_CHARS ? cv.text().substring(0, MAX_CV_CHARS) : cv.text();
        AiResult result = ai.run(userId, new AiRequest("PROFILE_DRAFT", VERSION, INSTRUCTIONS,
                List.of(new AiDocument("cv", text)),
                "Compila il JSON con i dati del candidato ricavati dal documento cv.", MAX_OUTPUT_TOKENS));
        return parse(result.text(), cv.filename(), result.cached());
    }

    // ---------- lettura della risposta ----------

    static Draft parse(String raw, String filename, boolean cached) {
        JsonNode root = readJson(raw);
        Integer years = null;
        JsonNode y = root.path("yearsExperience");
        if (y.isNumber() && y.asInt() >= 0 && y.asInt() <= 60) years = y.asInt();
        return new Draft(
                limited(TextCleaner.line(text(root.path("headline"))), 200),
                limited(TextCleaner.multiline(text(root.path("summary"))), 3000),
                limited(TextCleaner.multiline(text(root.path("experience"))), 8000),
                list(root.path("skills")), list(root.path("languages")), years, filename, cached);
    }

    private static JsonNode readJson(String raw) {
        String s = raw == null ? "" : raw.strip();
        int a = s.indexOf('{');
        int b = s.lastIndexOf('}');
        if (a < 0 || b <= a) throw unusable();
        try {
            JsonNode node = JSON.readTree(s.substring(a, b + 1));
            if (node == null || !node.isObject()) throw unusable();
            return node;
        } catch (RuntimeException e) {
            if (e instanceof ApiException) throw e;
            throw unusable();
        }
    }

    private static ApiException unusable() {
        return new ApiException(HttpStatus.BAD_GATEWAY,
                "Il servizio di IA non ha restituito una bozza leggibile: riprova o compila il profilo a mano");
    }

    /** Testo o elenco di righe (alcuni modelli restituiscono le esperienze come array). */
    private static String text(JsonNode n) {
        if (n == null || n.isNull() || n.isMissingNode()) return "";
        if (n.isArray()) {
            List<String> rows = new ArrayList<>();
            n.forEach(x -> rows.add(x.asString("")));
            return String.join("\n", rows);
        }
        return n.asString("");
    }

    /** Elenco ripulito senza rifiutare nulla: voci vuote e doppioni scartati, lunghezze e numero limitati. */
    private static List<String> list(JsonNode n) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (n != null && n.isArray()) {
            for (JsonNode x : n) {
                String t = TextCleaner.line(x.asString("").replace(',', ' '));
                if (t.length() > CandidateProfileService.MAX_ITEM_CHARS) t = t.substring(0, CandidateProfileService.MAX_ITEM_CHARS).strip();
                if (!t.isEmpty() && seen.add(t.toLowerCase())) out.add(t);
                if (out.size() >= CandidateProfileService.MAX_ITEMS) break;
            }
        }
        return out;
    }

    private static String limited(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).strip();
    }

    static final String INSTRUCTIONS = """
            Sei un assistente che legge il CV di un candidato e ne ricava i dati per un profilo.
            Rispondi solo con un oggetto JSON con queste chiavi, senza testo prima o dopo e senza recinti di codice:
            - "headline": titolo professionale in una riga (massimo 100 caratteri);
            - "summary": riepilogo di tre o quattro frasi (massimo 600 caratteri), scritto in modo neutro;
            - "experience": esperienze di lavoro, una per paragrafo, nel formato "Ruolo - Azienda (periodo): attività e risultati principali", dalla più recente (massimo 5000 caratteri);
            - "skills": elenco di competenze tecniche e professionali (massimo 30 voci brevi);
            - "languages": elenco delle lingue, con il livello solo se scritto nel CV;
            - "yearsExperience": numero intero di anni di esperienza professionale, solo se si ricava con sicurezza dalle date; altrimenti null.
            Regole:
            - Usa solo ciò che è scritto nel CV. Non inventare, non dedurre e non abbellire. Se un dato manca, lascia stringa vuota, elenco vuoto o null.
            - Scrivi nella lingua del CV.
            - Non riportare indirizzo, telefono, email, data di nascita o altri recapiti.
            """;
}
