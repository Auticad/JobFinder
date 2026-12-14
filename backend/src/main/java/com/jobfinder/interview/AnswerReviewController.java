package com.jobfinder.interview;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** Valutazione con IA della risposta scritta dall'utente (richiede IA attiva, consenso, quota e budget). */
@RestController
@RequestMapping("/api/interview")
public class AnswerReviewController {

    public record ReviewRequest(String questionId, String lang, String answer) {}

    private final AnswerReviewService reviews;

    public AnswerReviewController(AnswerReviewService reviews) {
        this.reviews = reviews;
    }

    @PostMapping("/review")
    public AnswerReviewService.Result review(Authentication auth, @RequestBody ReviewRequest body) {
        return reviews.review(auth.getName(), body.questionId(), body.lang(), body.answer());
    }
}
