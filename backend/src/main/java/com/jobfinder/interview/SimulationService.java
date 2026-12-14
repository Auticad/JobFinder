package com.jobfinder.interview;

import com.jobfinder.ai.AiDocument;
import com.jobfinder.ai.AiRequest;
import com.jobfinder.ai.AiResult;
import com.jobfinder.ai.AiService;
import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import com.jobfinder.interview.QuestionBank.Question;
import com.jobfinder.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.util.*;

/**
 * Simulazione di colloquio (Fase 14). Il server sceglie le domande e non conserva nulla della sessione: le risposte restano
 * nel browser finché l'utente non chiede la valutazione, che usa una sola chiamata di IA per tutte (una sola unità di quota).
 * Del risultato si salvano solo i punteggi, mai il testo scritto dall'utente. La media e le medie per argomento le calcola il
 * programma; all'IA si chiedono i giudizi sulle singole risposte e una sintesi a parole.
 */
@Service
public class SimulationService {

    private static final Logger log = LoggerFactory.getLogger(SimulationService.class);

    static final int HISTORY_LIMIT = 50;
    static final int LIST_LIMIT = 20;
    static final Set<String> KINDS = Set.of("tech", "hr", "mixed");

    public record StartQuestion(String id, String topic, String kind, int level, String text) {}

    public record Start(String lang, String kind, List<StartQuestion> questions) {}

    public record AnswerIn(String questionId, String answer) {}

    public record ItemResult(int position, String questionId, String topic, String kind, int level, boolean skipped,
                             boolean evaluated, Integer score, String verdict, List<String> covered, List<String> missing,
                             List<String> mistakes, String advice) {}

    public record TopicAverage(String topic, String kind, double average, int count) {}

    public record Result(long id, LocalDateTime createdAt, String lang, String kind, int total, int skipped, int evaluated,
                         double average, String verdict, List<ItemResult> items, List<TopicAverage> topics,
                         SimulationParser.Summary summary, boolean cached, String provider, String model) {}

    public record Entry(long id, LocalDateTime createdAt, String lang, String kind, int total, int skipped, int evaluated, double average) {}

    public record StoredItem(int position, String questionId, String topic, String kind, Integer level, boolean skipped, Integer score) {}

    public record Detail(Entry entry, List<StoredItem> items) {}

    private final AiService ai;
    private final QuestionBank bank;
    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final TransactionTemplate tx;
    private final InterviewProgressService progress;
    private final Random random = new Random();

    public SimulationService(AiService ai, QuestionBank bank, UserRepository users, JdbcTemplate jdbc, TransactionTemplate tx,
                             InterviewProgressService progress) {
        this.ai = ai;
        this.bank = bank;
        this.users = users;
        this.jdbc = jdbc;
        this.tx = tx;
        this.progress = progress;
    }

    // ---------------------------------------------------------------- avvio

    public Start start(String username, String lang, String kind, List<String> topics, Integer level, Integer count, Boolean skipKnown) {
        long userId = userId(username);
        String l = language(lang);
        String k = kind == null || kind.isBlank() ? "mixed" : kind.strip().toLowerCase();
        if (!KINDS.contains(k)) throw ApiException.badRequest("Tipo non valido: usa tech, hr o mixed");
        int lv = level == null ? 0 : level;
        if (lv != 0 && (lv < QuestionBank.MIN_LEVEL || lv > QuestionBank.MAX_LEVEL)) throw ApiException.badRequest("Livello non valido: usa 1, 2 o 3");
        int n = count == null ? SimulationPicker.DEFAULT_COUNT : count;
        if (n < 5 || n > SimulationPicker.MAX_COUNT) throw ApiException.badRequest("Il numero di domande deve essere tra 5 e " + SimulationPicker.MAX_COUNT);

        List<String> chosen = new ArrayList<>();
        if (topics != null) {
            Set<String> valid = new HashSet<>();
            bank.topics().stream().filter(t -> "tech".equals(t.kind())).forEach(t -> valid.add(t.topic()));
            for (String t : topics) {
                String s = t == null ? "" : t.strip();
                if (s.isEmpty()) continue;
                if (!valid.contains(s)) throw ApiException.badRequest("Argomento non valido: " + s);
                chosen.add(s);
            }
        }

        Set<String> known = new HashSet<>();
        for (InterviewProgressService.Mark m : progress.list(userId)) if (InterviewProgressService.KNOWN.equals(m.status())) known.add(m.questionId());
        List<Question> picked = SimulationPicker.pick(bank, k, chosen, lv, n, Boolean.TRUE.equals(skipKnown), known, random);
        if (picked.size() < SimulationPicker.MIN_QUESTIONS) {
            throw ApiException.badRequest("Con questi filtri ci sono troppe poche domande: allarga la scelta");
        }
        List<StartQuestion> out = picked.stream().map(q -> new StartQuestion(q.id(), q.topic(), q.kind(), q.level(), q.q().get(l))).toList();
        return new Start(l, k, out);
    }

    // ---------------------------------------------------------------- valutazione

    public Result evaluate(String username, String lang, List<AnswerIn> answers) {
        long userId = userId(username);
        String l = language(lang);
        if (answers == null || answers.size() < SimulationPicker.MIN_QUESTIONS || answers.size() > SimulationPicker.MAX_COUNT) {
            throw ApiException.badRequest("Servono da " + SimulationPicker.MIN_QUESTIONS + " a " + SimulationPicker.MAX_COUNT + " domande");
        }
        List<Question> questions = new ArrayList<>();
        List<String> texts = new ArrayList<>();      // "" se la domanda è saltata
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < answers.size(); i++) {
            AnswerIn a = answers.get(i);
            String id = a == null || a.questionId() == null ? "" : a.questionId().strip();
            Question q = bank.byId(id).orElseThrow(() -> ApiException.badRequest("Domanda non valida nella simulazione"));
            if (!seen.add(id)) throw ApiException.badRequest("Domanda ripetuta nella simulazione");
            String text = TextCleaner.document(a.answer() == null ? "" : a.answer());
            if (text.length() > SimulationPrompts.MAX_ANSWER_CHARS) {
                throw ApiException.badRequest("La risposta alla domanda " + (i + 1) + " è troppo lunga: al massimo "
                        + SimulationPrompts.MAX_ANSWER_CHARS + " caratteri");
            }
            questions.add(q);
            texts.add(text.length() < SimulationPrompts.MIN_ANSWER_CHARS ? "" : text);
        }
        List<Integer> answered = new ArrayList<>();
        for (int i = 0; i < texts.size(); i++) if (!texts.get(i).isEmpty()) answered.add(i + 1);
        if (answered.isEmpty()) throw ApiException.badRequest("Rispondi ad almeno una domanda per ottenere la valutazione");

        List<AiDocument> docs = new ArrayList<>();
        for (int n : answered) {
            Question q = questions.get(n - 1);
            docs.add(new AiDocument("d" + n + "_domanda", q.q().get(l)));
            docs.add(new AiDocument("d" + n + "_riferimento", q.a().get(l)));
            docs.add(new AiDocument("d" + n + "_risposta", texts.get(n - 1)));
        }
        AiRequest request = new AiRequest(SimulationPrompts.PURPOSE, SimulationPrompts.VERSION, SimulationPrompts.INSTRUCTIONS, docs,
                SimulationPrompts.task(questions, answered, l), SimulationPrompts.maxOutputTokens(answered.size()));
        AiResult result = ai.run(userId, request);

        SimulationParser.Parsed parsed;
        try {
            parsed = SimulationParser.parse(result.text(), new HashSet<>(answered));
        } catch (ApiException e) {
            ai.forget(userId, request);   // la risposta inutilizzabile non deve restare in cache
            log.warn("Valutazione della simulazione non leggibile: utente {}", userId);
            throw e;
        }

        List<ItemResult> items = new ArrayList<>();
        int skipped = 0;
        int evaluated = 0;
        int sum = 0;
        Map<String, int[]> perTopic = new LinkedHashMap<>();   // argomento → {somma, numero}
        for (int i = 0; i < questions.size(); i++) {
            Question q = questions.get(i);
            int pos = i + 1;
            if (texts.get(i).isEmpty()) {
                skipped++;
                items.add(new ItemResult(pos, q.id(), q.topic(), q.kind(), q.level(), true, false, 0, "WEAK", List.of(), List.of(), List.of(), ""));
                add(perTopic, q, 0);
            } else if (parsed.items().containsKey(pos)) {
                SimulationParser.Item it = parsed.items().get(pos);
                evaluated++;
                sum += it.score();
                items.add(new ItemResult(pos, q.id(), q.topic(), q.kind(), q.level(), false, true, it.score(), it.verdict(), it.covered(),
                        it.missing(), it.mistakes(), it.advice()));
                add(perTopic, q, it.score());
            } else {
                items.add(new ItemResult(pos, q.id(), q.topic(), q.kind(), q.level(), false, false, null, null, List.of(), List.of(), List.of(), ""));
            }
        }
        double average = BigDecimal.valueOf(sum).divide(BigDecimal.valueOf(evaluated + skipped), 1, RoundingMode.HALF_UP).doubleValue();
        List<TopicAverage> topics = new ArrayList<>();
        for (Map.Entry<String, int[]> e : perTopic.entrySet()) {
            Question any = questions.stream().filter(q -> q.topic().equals(e.getKey())).findFirst().orElseThrow();
            double avg = BigDecimal.valueOf(e.getValue()[0]).divide(BigDecimal.valueOf(e.getValue()[1]), 1, RoundingMode.HALF_UP).doubleValue();
            topics.add(new TopicAverage(e.getKey(), any.kind(), avg, e.getValue()[1]));
        }
        topics.sort(Comparator.comparingDouble(TopicAverage::average));   // dall'argomento più debole

        String kind = kindOf(questions);
        final int fSkipped = skipped;
        final int fEvaluated = evaluated;
        long id = save(userId, l, kind, questions.size(), fSkipped, fEvaluated, average, result, items);
        log.info("Simulazione valutata: utente {}, {} domande, {} valutate, media {}, in cache: {}", userId, questions.size(), evaluated, average, result.cached());
        return new Result(id, LocalDateTime.now(), l, kind, questions.size(), skipped, evaluated, average, verdict(average), items, topics,
                parsed.summary(), result.cached(), result.provider(), result.model());
    }

    private static void add(Map<String, int[]> map, Question q, int score) {
        int[] v = map.computeIfAbsent(q.topic(), k -> new int[2]);
        v[0] += score;
        v[1]++;
    }

    static String kindOf(List<Question> questions) {
        boolean hr = questions.stream().anyMatch(q -> "hr".equals(q.kind()));
        boolean tech = questions.stream().anyMatch(q -> "tech".equals(q.kind()));
        return hr && tech ? "mixed" : hr ? "hr" : "tech";
    }

    static String verdict(double average) {
        if (average >= AnswerReviewParser.STRONG_FROM) return "STRONG";
        if (average >= AnswerReviewParser.PARTIAL_FROM) return "PARTIAL";
        return "WEAK";
    }

    private long save(long userId, String lang, String kind, int total, int skipped, int evaluated, double average, AiResult result,
                      List<ItemResult> items) {
        Long id = tx.execute(status -> {
            Long newId = jdbc.queryForObject("""
                    INSERT INTO interview_simulation (user_id, lang, kind, total, skipped, evaluated, average, provider, model)
                    VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?) RETURNING id
                    """, Long.class, userId, lang, kind, total, skipped, evaluated, average, result.provider(), result.model());
            for (ItemResult it : items) {
                jdbc.update("INSERT INTO interview_simulation_item (simulation_id, position, question_id, skipped, score) VALUES (?, ?, ?, ?, ?)",
                        newId, it.position(), it.questionId(), it.skipped(), it.skipped() ? null : it.score());
            }
            jdbc.update("""
                    DELETE FROM interview_simulation WHERE user_id = ?
                    AND id NOT IN (SELECT id FROM interview_simulation WHERE user_id = ? ORDER BY id DESC LIMIT ?)
                    """, userId, userId, HISTORY_LIMIT);
            return newId;
        });
        return Objects.requireNonNull(id);
    }

    // ---------------------------------------------------------------- storico

    public List<Entry> list(String username) {
        return jdbc.query("""
                SELECT id, created_at, lang, kind, total, skipped, evaluated, average FROM interview_simulation
                WHERE user_id = ? ORDER BY id DESC LIMIT ?
                """, (rs, i) -> entry(rs), userId(username), LIST_LIMIT);
    }

    public Detail detail(String username, long id) {
        long userId = userId(username);
        List<Entry> found = jdbc.query("""
                SELECT id, created_at, lang, kind, total, skipped, evaluated, average FROM interview_simulation
                WHERE id = ? AND user_id = ?
                """, (rs, i) -> entry(rs), id, userId);
        if (found.isEmpty()) throw ApiException.notFound("Simulazione non trovata");
        List<StoredItem> items = jdbc.query("""
                SELECT position, question_id, skipped, score FROM interview_simulation_item WHERE simulation_id = ? ORDER BY position
                """, (rs, i) -> {
            String qid = rs.getString(2);
            Question q = bank.byId(qid).orElse(null);
            int score = rs.getInt(4);
            Integer s = rs.wasNull() ? null : score;
            return new StoredItem(rs.getInt(1), qid, q == null ? null : q.topic(), q == null ? null : q.kind(),
                    q == null ? null : q.level(), rs.getBoolean(3), s);
        }, id);
        return new Detail(found.get(0), items);
    }

    public void delete(String username, long id) {
        int removed = jdbc.update("DELETE FROM interview_simulation WHERE id = ? AND user_id = ?", id, userId(username));
        if (removed == 0) throw ApiException.notFound("Simulazione non trovata");
    }

    // ---------------------------------------------------------------- interni

    private static Entry entry(java.sql.ResultSet rs) throws java.sql.SQLException {
        return new Entry(rs.getLong(1), rs.getTimestamp(2).toLocalDateTime(), rs.getString(3), rs.getString(4), rs.getInt(5),
                rs.getInt(6), rs.getInt(7), rs.getBigDecimal(8).doubleValue());
    }

    private static String language(String lang) {
        String l = lang == null || lang.isBlank() ? "it" : lang.strip().toLowerCase();
        if (!QuestionBank.LANGUAGES.contains(l)) throw ApiException.badRequest("Lingua non supportata: usa it o en");
        return l;
    }

    private long userId(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }
}
