package com.jobfinder.interview;

import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.*;

/**
 * Legge il giudizio del modello su una simulazione e lo mette in sicurezza: è solo un dato da controllare. Punteggi limitati
 * a 0-10, liste e testi con un tetto, numeri di domanda non attesi ignorati. Se per una domanda manca un giudizio valido
 * la domanda risulta «non valutata» (non vale zero): la simulazione è inutilizzabile solo se non ne resta nessuna.
 */
final class SimulationParser {

    static final int MAX_ITEMS = 2;
    static final int MAX_ITEM_CHARS = 250;
    static final int MAX_ADVICE_CHARS = 300;
    static final int MAX_SUMMARY_ITEMS = 3;
    static final int MAX_SUMMARY_CHARS = 300;
    static final int MAX_SUMMARY_ADVICE_CHARS = 500;

    record Item(int score, String verdict, List<String> covered, List<String> missing, List<String> mistakes, String advice) {}

    record Summary(List<String> strengths, List<String> weaknesses, String advice) {}

    /** items: per numero di domanda, solo quelli validi e attesi. */
    record Parsed(Map<Integer, Item> items, Summary summary) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private SimulationParser() {}

    static Parsed parse(String raw, Set<Integer> expected) {
        JsonNode root = readJson(raw);
        Map<Integer, Item> items = new LinkedHashMap<>();
        JsonNode list = root.path("items");
        if (list.isArray()) {
            for (JsonNode node : list) {
                Integer n = number(node.path("n"));
                Integer score = scoreOf(node.path("score"));
                if (n == null || score == null || !expected.contains(n) || items.containsKey(n)) continue;
                items.put(n, new Item(score, AnswerReviewParser.verdict(score), lines(node.path("covered"), MAX_ITEMS, MAX_ITEM_CHARS),
                        lines(node.path("missing"), MAX_ITEMS, MAX_ITEM_CHARS), lines(node.path("mistakes"), MAX_ITEMS, MAX_ITEM_CHARS),
                        cut(TextCleaner.line(node.path("advice").asString("")), MAX_ADVICE_CHARS)));
            }
        }
        if (items.isEmpty()) throw unusable();
        JsonNode s = root.path("summary");
        Summary summary = new Summary(lines(s.path("strengths"), MAX_SUMMARY_ITEMS, MAX_SUMMARY_CHARS),
                lines(s.path("weaknesses"), MAX_SUMMARY_ITEMS, MAX_SUMMARY_CHARS),
                cut(TextCleaner.line(s.path("advice").asString("")), MAX_SUMMARY_ADVICE_CHARS));
        return new Parsed(items, summary);
    }

    private static Integer number(JsonNode node) {
        if (node.isNumber()) return node.asDouble() == Math.rint(node.asDouble()) ? node.asInt() : null;
        if (node.isString() && node.asString("").strip().matches("\\d{1,2}")) return Integer.parseInt(node.asString("").strip());
        return null;
    }

    private static Integer scoreOf(JsonNode node) {
        double v;
        if (node.isNumber()) v = node.asDouble();
        else if (node.isString() && node.asString("").strip().matches("\\d{1,2}(\\.\\d+)?")) v = Double.parseDouble(node.asString("").strip());
        else return null;
        return (int) Math.max(0, Math.min(10, Math.round(v)));
    }

    private static List<String> lines(JsonNode node, int max, int maxChars) {
        List<String> out = new ArrayList<>();
        if (!node.isArray()) return out;
        for (JsonNode n : node) {
            String s = cut(TextCleaner.line(n.asString("")), maxChars);
            if (!s.isEmpty() && out.size() < max) out.add(s);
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
        return AnswerReviewParser.unusable();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max).strip();
    }
}
