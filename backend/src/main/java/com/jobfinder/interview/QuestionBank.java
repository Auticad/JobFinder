package com.jobfinder.interview;

import org.springframework.core.io.Resource;
import org.springframework.core.io.support.PathMatchingResourcePatternResolver;
import org.springframework.stereotype.Component;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.io.IOException;
import java.io.InputStream;
import java.util.*;

/**
 * Banco di domande per i colloqui, curato a mano e caricato all'avvio dai file {@code interview/*.json}
 * (uno per argomento). Niente IA e niente database: è un contenuto del programma, che si corregge modificando i file.
 * Se un file non è valido l'applicazione non parte, così un errore di compilazione dei contenuti non arriva all'utente.
 *
 * <p>Ogni domanda ha un livello (1 base, 2 intermedio, 3 avanzato, sempre pensati per un profilo junior) e
 * testi in italiano e inglese.</p>
 */
@Component
public class QuestionBank {

    public static final Set<String> LANGUAGES = Set.of("it", "en");
    public static final Set<String> KINDS = Set.of("tech", "hr");
    public static final int MIN_LEVEL = 1;
    public static final int MAX_LEVEL = 3;

    /** Una domanda con i testi in tutte le lingue. */
    public record Question(String id, String topic, String kind, int level, Map<String, String> q, Map<String, String> a) {}

    /** Un argomento del banco. */
    public record Topic(String topic, String kind, Map<String, String> title, int count) {}

    private final List<Topic> topics;
    private final List<Question> questions;

    public QuestionBank() {
        this("classpath*:interview/*.json");
    }

    QuestionBank(String pattern) {
        List<Topic> loadedTopics = new ArrayList<>();
        List<Question> loadedQuestions = new ArrayList<>();
        JsonMapper json = JsonMapper.builder().build();
        try {
            Resource[] files = new PathMatchingResourcePatternResolver().getResources(pattern);
            Arrays.sort(files, Comparator.comparing(r -> String.valueOf(r.getFilename())));
            for (Resource file : files) {
                try (InputStream in = file.getInputStream()) {
                    read(json.readTree(in), file.getFilename(), loadedTopics, loadedQuestions);
                }
            }
        } catch (IOException e) {
            throw new IllegalStateException("Banco di domande non leggibile: " + e.getMessage(), e);
        }
        Set<String> ids = new HashSet<>();
        for (Question q : loadedQuestions) {
            if (!ids.add(q.id())) throw new IllegalStateException("Domanda duplicata nel banco: " + q.id());
        }
        this.topics = List.copyOf(loadedTopics);
        this.questions = List.copyOf(loadedQuestions);
    }

    private static void read(JsonNode root, String file, List<Topic> topics, List<Question> questions) {
        String topic = text(root, "topic", file);
        String kind = text(root, "kind", file);
        if (!KINDS.contains(kind)) throw invalid(file, "tipo sconosciuto: " + kind);
        Map<String, String> title = languages(root.get("title"), file, "titolo");
        JsonNode list = root.get("questions");
        if (list == null || !list.isArray() || list.isEmpty()) throw invalid(file, "nessuna domanda");
        int n = 0;
        for (JsonNode node : list) {
            String id = text(node, "id", file);
            if (!id.startsWith(topic + "-")) throw invalid(file, "l'id " + id + " non inizia con «" + topic + "-»");
            int level = node.path("level").asInt(0);
            if (level < MIN_LEVEL || level > MAX_LEVEL) throw invalid(file, "livello non valido in " + id);
            questions.add(new Question(id, topic, kind, level,
                    languages(node.get("q"), file, id + ": domanda"), languages(node.get("a"), file, id + ": risposta")));
            n++;
        }
        topics.add(new Topic(topic, kind, title, n));
    }

    private static Map<String, String> languages(JsonNode node, String file, String what) {
        if (node == null || !node.isObject()) throw invalid(file, what + " mancante");
        Map<String, String> out = new LinkedHashMap<>();
        for (String lang : LANGUAGES) {
            String value = node.path(lang).asString("").strip();
            if (value.isEmpty()) throw invalid(file, what + " manca in «" + lang + "»");
            out.put(lang, value);
        }
        return Collections.unmodifiableMap(out);
    }

    private static String text(JsonNode node, String field, String file) {
        String value = node.path(field).asString("").strip();
        if (value.isEmpty()) throw invalid(file, "campo «" + field + "» mancante");
        return value;
    }

    private static IllegalStateException invalid(String file, String message) {
        return new IllegalStateException("Banco di domande non valido (" + file + "): " + message);
    }

    // ---------------------------------------------------------------- lettura

    public List<Topic> topics() {
        return topics;
    }

    public List<Question> all() {
        return questions;
    }

    /** Domande filtrate; i parametri null o vuoti non filtrano. */
    public List<Question> find(String kind, String topic, Integer level) {
        return questions.stream()
                .filter(q -> kind == null || kind.isBlank() || q.kind().equals(kind))
                .filter(q -> topic == null || topic.isBlank() || q.topic().equals(topic))
                .filter(q -> level == null || q.level() == level)
                .toList();
    }

    public Optional<Question> byId(String id) {
        return questions.stream().filter(q -> q.id().equals(id)).findFirst();
    }
}
