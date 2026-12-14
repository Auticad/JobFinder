package com.jobfinder.interview;

import com.jobfinder.ai.AiDocument;
import com.jobfinder.ai.AiRequest;
import com.jobfinder.ai.AiResult;
import com.jobfinder.ai.AiService;
import com.jobfinder.candidate.TextCleaner;
import com.jobfinder.common.ApiException;
import com.jobfinder.interview.QuestionBank.Question;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.util.List;

/**
 * Valutazione con IA della risposta scritta dall'utente a una domanda del banco (Fase 13). Parte verso il servizio di IA
 * solo la domanda, la risposta di riferimento e il testo scritto: niente CV, niente profilo. Il testo dell'utente non
 * viene salvato dal portale; resta, cifrato, solo la risposta del modello nella cache dell'IA (30 giorni, cancellata
 * con la revoca del consenso). Quota, budget e consenso sono quelli di {@link AiService}.
 */
@Service
public class AnswerReviewService {

    private static final Logger log = LoggerFactory.getLogger(AnswerReviewService.class);

    /** Esito mostrato all'utente. {@code cached}: nessuna chiamata, quindi nessuna quota usata. */
    public record Result(String questionId, int score, String verdict, List<String> covered, List<String> missing,
                         List<String> mistakes, String advice, boolean cached, String provider, String model) {}

    private final AiService ai;
    private final QuestionBank bank;
    private final UserRepository users;

    public AnswerReviewService(AiService ai, QuestionBank bank, UserRepository users) {
        this.ai = ai;
        this.bank = bank;
        this.users = users;
    }

    public Result review(String username, String questionId, String lang, String answer) {
        User user = users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
        long userId = user.getId();

        String l = lang == null || lang.isBlank() ? "it" : lang.strip().toLowerCase();
        if (!QuestionBank.LANGUAGES.contains(l)) throw ApiException.badRequest("Lingua non supportata: usa it o en");
        Question question = bank.byId(questionId == null ? "" : questionId.strip())
                .orElseThrow(() -> ApiException.notFound("Domanda non trovata"));

        String text = TextCleaner.document(answer);
        if (text.length() < AnswerReviewPrompts.MIN_ANSWER_CHARS) {
            throw ApiException.badRequest("La risposta è troppo breve per essere valutata (almeno "
                    + AnswerReviewPrompts.MIN_ANSWER_CHARS + " caratteri)");
        }
        if (text.length() > AnswerReviewPrompts.MAX_ANSWER_CHARS) {
            throw ApiException.badRequest("La risposta è troppo lunga: al massimo " + AnswerReviewPrompts.MAX_ANSWER_CHARS
                    + " caratteri, come a un colloquio");
        }

        AiRequest request = new AiRequest(AnswerReviewPrompts.PURPOSE, AnswerReviewPrompts.VERSION,
                AnswerReviewPrompts.INSTRUCTIONS,
                List.of(new AiDocument("domanda", question.q().get(l)),
                        new AiDocument("riferimento", question.a().get(l)),
                        new AiDocument("risposta_candidato", text)),
                AnswerReviewPrompts.task(question, l), AnswerReviewPrompts.MAX_OUTPUT_TOKENS);
        AiResult result = ai.run(userId, request);

        AnswerReviewParser.Review review;
        try {
            review = AnswerReviewParser.parse(result.text());
        } catch (ApiException e) {
            ai.forget(userId, request);   // la risposta inutilizzabile non deve restare in cache
            log.warn("Valutazione risposta non leggibile: utente {}, domanda {}", userId, question.id());
            throw e;
        }
        log.info("Risposta valutata: utente {}, domanda {}, punteggio {}, in cache: {}", userId, question.id(), review.score(), result.cached());
        return new Result(question.id(), review.score(), review.verdict(), review.covered(), review.missing(),
                review.mistakes(), review.advice(), result.cached(), result.provider(), result.model());
    }
}
