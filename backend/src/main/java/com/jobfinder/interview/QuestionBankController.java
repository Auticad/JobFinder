package com.jobfinder.interview;

import com.jobfinder.common.ApiException;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/** Banco di domande per i colloqui: sola lettura, per gli utenti loggati. */
@RestController
@RequestMapping("/api/interview")
public class QuestionBankController {

    /** Una domanda nella lingua richiesta. */
    public record QuestionView(String id, String topic, String kind, int level, String question, String answer) {}

    /** Un argomento con il titolo nella lingua richiesta. */
    public record TopicView(String topic, String kind, String title, int count) {}

    private final QuestionBank bank;

    public QuestionBankController(QuestionBank bank) {
        this.bank = bank;
    }

    @GetMapping("/topics")
    public List<TopicView> topics(@RequestParam(defaultValue = "it") String lang) {
        String l = language(lang);
        return bank.topics().stream().map(t -> new TopicView(t.topic(), t.kind(), t.title().get(l), t.count())).toList();
    }

    @GetMapping("/questions")
    public List<QuestionView> questions(@RequestParam(defaultValue = "it") String lang,
                                        @RequestParam(required = false) String kind,
                                        @RequestParam(required = false) String topic,
                                        @RequestParam(required = false) Integer level) {
        String l = language(lang);
        if (kind != null && !kind.isBlank() && !QuestionBank.KINDS.contains(kind)) throw ApiException.badRequest("Tipo non valido: usa tech o hr");
        if (level != null && (level < QuestionBank.MIN_LEVEL || level > QuestionBank.MAX_LEVEL)) {
            throw ApiException.badRequest("Livello non valido: da 1 a 3");
        }
        return bank.find(kind, topic, level).stream()
                .map(q -> new QuestionView(q.id(), q.topic(), q.kind(), q.level(), q.q().get(l), q.a().get(l)))
                .toList();
    }

    private static String language(String lang) {
        String l = lang == null ? "it" : lang.trim().toLowerCase();
        if (!QuestionBank.LANGUAGES.contains(l)) throw ApiException.badRequest("Lingua non supportata: usa it o en");
        return l;
    }
}
