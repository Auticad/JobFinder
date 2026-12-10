package com.jobfinder.evaluation;

import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

/**
 * Legge la risposta del modello e la mette in sicurezza: è solo dato da controllare, non un'istruzione.
 * Un requisito entra nel risultato solo se la sua citazione compare davvero nel testo dell'annuncio: un requisito
 * inventato produrrebbe consigli sbagliati ("ti manca X") su una cosa che l'annuncio non chiede.
 */
final class RequirementParser {

    static final int MAX_REQUIREMENTS = 15;
    static final int MAX_TERMS = 8;
    static final int MAX_LABEL = 80;
    static final int MAX_TERM = 60;
    static final int MAX_QUOTE = 300;

    /** type: MUST o NICE. {@code quote} è verificata sull'annuncio. */
    record Requirement(String label, String type, List<String> terms, String quote) {}

    /** Requisiti validi e numero di quelli scartati (citazione non trovata nell'annuncio, voci vuote o in eccesso). */
    record Parsed(List<Requirement> requirements, int dropped) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private RequirementParser() {}

    static Parsed parse(String raw, String adText) {
        JsonNode root = readJson(raw);
        JsonNode list = root.path("requirements");
        if (!list.isArray()) throw unusable();
        TermMatcher ad = new TermMatcher(adText);
        List<Requirement> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        int dropped = 0;
        for (JsonNode n : list) {
            if (out.size() >= MAX_REQUIREMENTS) {
                dropped++;
                continue;
            }
            String label = cut(TextCleaner.line(n.path("label").asString("")), MAX_LABEL);
            String quote = TextCleaner.line(n.path("quote").asString(""));
            List<String> terms = terms(n.path("terms"));
            if (terms.isEmpty() && !label.isEmpty()) terms = List.of(label);
            if (label.isEmpty() || terms.isEmpty() || !ad.containsPhrase(quote)) {
                dropped++;
                continue;
            }
            if (!seen.add(ResultKey.of(label))) {
                dropped++;
                continue;
            }
            String type = "MUST".equalsIgnoreCase(n.path("type").asString("").strip()) ? "MUST" : "NICE";
            out.add(new Requirement(label, type, terms, cut(quote, MAX_QUOTE)));
        }
        return new Parsed(out, dropped);
    }

    private static List<String> terms(JsonNode n) {
        List<String> out = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        if (n != null && n.isArray()) {
            for (JsonNode x : n) {
                String t = cut(TextCleaner.line(x.asString("")), MAX_TERM);
                if (!t.isEmpty() && !TermMatcher.tokenize(t).isEmpty() && seen.add(ResultKey.of(t))) out.add(t);
                if (out.size() >= MAX_TERMS) break;
            }
        }
        return out;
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
                "Il servizio di IA non ha restituito un elenco di requisiti leggibile: riprova");
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).strip();
    }

    /** Chiave per scartare i doppioni: minuscolo, senza accenti né spazi di troppo. */
    private static final class ResultKey {
        static String of(String s) {
            return CvReadability.fold(s).replaceAll("\\s+", " ");
        }
    }
}
