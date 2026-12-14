package com.jobfinder.cvtailor;

import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import org.springframework.http.HttpStatus;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.ArrayList;
import java.util.List;

/**
 * Legge la risposta del modello: è solo un dato da controllare. Il CV è obbligatorio e ripulito; i commenti sono liste
 * brevi con un tetto. Una risposta senza un CV utilizzabile è considerata inutilizzabile (il chiamante la toglie dalla cache).
 */
final class CvTailorParser {

    static final int MIN_CV_CHARS = 40;
    static final int MAX_ITEMS = 6;
    static final int MAX_ITEM_CHARS = 250;

    record Parsed(String cv, List<String> changes, List<String> gaps) {}

    private static final JsonMapper JSON = JsonMapper.builder().build();

    private CvTailorParser() {}

    static Parsed parse(String raw, int maxCvChars) {
        JsonNode root = readJson(raw);
        JsonNode cvNode = root.path("cv");
        String cv;
        if (cvNode.isArray()) {
            List<String> rows = new ArrayList<>();
            for (JsonNode n : cvNode) rows.add(n.asString(""));
            cv = String.join("\n", rows);
        } else {
            cv = cvNode.asString("");
        }
        cv = CvText.normalize(cv);
        if (cv.length() < MIN_CV_CHARS) throw unusable();
        if (cv.length() > maxCvChars) cv = cv.substring(0, maxCvChars).strip();
        return new Parsed(cv, lines(root.path("changes")), lines(root.path("gaps")));
    }

    private static List<String> lines(JsonNode node) {
        List<String> out = new ArrayList<>();
        if (!node.isArray()) return out;
        for (JsonNode n : node) {
            String s = TextCleaner.line(n.asString(""));
            if (s.length() > MAX_ITEM_CHARS) s = s.substring(0, MAX_ITEM_CHARS).strip();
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
        return new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA non ha prodotto un CV utilizzabile: riprova tra un momento");
    }
}
