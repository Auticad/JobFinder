package com.jobfinder.interview;

import com.jobfinder.common.ApiException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;

/** Progresso di allenamento dell'utente: per ogni domanda «sapevo» o «da ripassare». Ogni operazione vale solo per l'utente indicato. */
@Service
public class InterviewProgressService {

    public static final String KNOWN = "KNOWN";
    public static final String REVIEW = "REVIEW";
    /** Valore che toglie il segno da una domanda. */
    public static final String NONE = "NONE";
    private static final Set<String> VALID = Set.of(KNOWN, REVIEW, NONE);

    /** Lo stato di una domanda; {@code status} è assente (null) se la domanda non è segnata. */
    public record Mark(String questionId, String status) {}

    private final JdbcTemplate jdbc;
    private final QuestionBank bank;

    public InterviewProgressService(JdbcTemplate jdbc, QuestionBank bank) {
        this.jdbc = jdbc;
        this.bank = bank;
    }

    /** Segni dell'utente, limitati alle domande che oggi esistono nel banco. */
    public List<Mark> list(long userId) {
        return jdbc.query("SELECT question_id, status FROM interview_progress WHERE user_id = ? ORDER BY question_id",
                        (rs, i) -> new Mark(rs.getString(1), rs.getString(2)), userId)
                .stream().filter(m -> bank.byId(m.questionId()).isPresent()).toList();
    }

    public Mark set(long userId, String questionId, String status) {
        if (bank.byId(questionId).isEmpty()) throw ApiException.notFound("Domanda non trovata");
        String s = status == null ? "" : status.trim().toUpperCase();
        if (!VALID.contains(s)) throw ApiException.badRequest("Stato non valido: usa KNOWN, REVIEW o NONE");
        if (NONE.equals(s)) {
            jdbc.update("DELETE FROM interview_progress WHERE user_id = ? AND question_id = ?", userId, questionId);
            return new Mark(questionId, null);
        }
        jdbc.update("""
                INSERT INTO interview_progress (user_id, question_id, status, updated_at) VALUES (?, ?, ?, NOW())
                ON CONFLICT (user_id, question_id) DO UPDATE SET status = EXCLUDED.status, updated_at = NOW()
                """, userId, questionId, s);
        return new Mark(questionId, s);
    }

    /** Azzera i segni di un argomento, o tutti se {@code topic} è vuoto. Restituisce quanti ne ha tolti. */
    public int reset(long userId, String topic) {
        if (topic == null || topic.isBlank()) {
            return jdbc.update("DELETE FROM interview_progress WHERE user_id = ?", userId);
        }
        List<String> ids = bank.find(null, topic, null).stream().map(QuestionBank.Question::id).toList();
        if (ids.isEmpty()) throw ApiException.badRequest("Argomento non valido");
        int removed = 0;
        for (String id : ids) {
            removed += jdbc.update("DELETE FROM interview_progress WHERE user_id = ? AND question_id = ?", userId, id);
        }
        return removed;
    }
}
