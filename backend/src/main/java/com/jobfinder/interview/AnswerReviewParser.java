package com.jobfinder.interview;

import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Legge il giudizio del modello e lo mette in sicurezza: è solo un dato da controllare. Il punteggio è limitato
 * a 0-10, le liste e i testi hanno un tetto, e il giudizio sintetico (solida, parziale, da rivedere) lo decide il
 * programma dal punteggio, non il modello.
 */
final class AnswerReviewParser {

    static final int MAX_ITEMS = 4;
    static final int MAX_ITEM_CHARS = 300;
    static final int MAX_ADVICE_CHARS = 500;
    static final int STRONG_FROM = 8;
    static final int PARTIAL_FROM = 5;

    /** verdict: STRONG, PARTIAL o WEAK, ricavato dal punteggio. */
    record Review(int score, String verdict, List<String> covered, List<String> missing, List<String> mistakes, String advice) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private AnswerReviewParser() {}

    static Review parse(String raw) {
        JsonNode root = readJson(raw);
        JsonNode scoreNode = root.path("score");
        if (!scoreNode.isNumber() && !(scoreNode.isString() && scoreNode.asString("").strip().matches("\\d{1,2}(\\.\\d+)?"))) {
            throw unusable();
        }
        double rawScore = scoreNode.isNumber() ? scoreNode.asDouble() : Double.parseDouble(scoreNode.asString("").strip());
        int score = (int) Math.max(0, Math.min(10, Math.round(rawScore)));
        return new Review(score, verdict(score), items(root.path("covered")), items(root.path("missing")),
                items(root.path("mistakes")), cut(TextCleaner.line(root.path("advice").asString("")), MAX_ADVICE_CHARS));
    }

    static String verdict(int score) {
        if (score >= STRONG_FROM) return "STRONG";
        if (score >= PARTIAL_FROM) return "PARTIAL";
        return "WEAK";
    }

    private static List<String> items(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (!node.isArray()) return out;
        for (JsonNode n : node) {
            String s = cut(TextCleaner.line(n.asString("")), MAX_ITEM_CHARS);
            if (!s.isEmpty() && out.size() < MAX_ITEMS) out.add(s);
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

    static ApiException unusable() {
        return new ApiException(HttpStatus.BAD_GATEWAY,
                "Il servizio di IA non ha restituito una valutazione leggibile: riprova tra un momento");
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).strip();
    }
}
