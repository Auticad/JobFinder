package com.jobfinder.interview;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/** Allenamento ai colloqui: progresso dell'utente e preparazione a partire da un annuncio. */
@RestController
@RequestMapping("/api/interview")
public class InterviewTrainingController {

    /** Quanta parte della descrizione si legge per suggerire gli argomenti (come per le lettere). */
    static final int MAX_DESCRIPTION_CHARS = 6000;

    public record SetRequest(String status) {}

    /** Preparazione al colloquio per un annuncio: gli argomenti tecnici che l'annuncio richiama. L'HR vale sempre. */
    public record Preparation(long adId, String title, String company, String applicationStatus, LocalDateTime interviewAt,
                              List<InterviewTopicSuggester.Suggestion> topics) {}

    private final InterviewProgressService progress;
    private final AdSearchService ads;
    private final JdbcTemplate jdbc;
    private final UserRepository users;

    public InterviewTrainingController(InterviewProgressService progress, AdSearchService ads, JdbcTemplate jdbc, UserRepository users) {
        this.progress = progress;
        this.ads = ads;
        this.jdbc = jdbc;
        this.users = users;
    }

    @GetMapping("/progress")
    public List<InterviewProgressService.Mark> list(Authentication auth) {
        return progress.list(userId(auth));
    }

    @PutMapping("/progress/{questionId}")
    public InterviewProgressService.Mark set(Authentication auth, @PathVariable String questionId, @RequestBody SetRequest body) {
        return progress.set(userId(auth), questionId, body == null ? null : body.status());
    }

    @DeleteMapping("/progress")
    public Map<String, Integer> reset(Authentication auth, @RequestParam(required = false) String topic) {
        return Map.of("removed", progress.reset(userId(auth), topic));
    }

    @GetMapping("/prepare")
    public Preparation prepare(Authentication auth, @RequestParam long adId) {
        AdItem ad = ads.get(auth.getName(), adId);   // 404 se l'annuncio non è tra quelli dell'utente
        List<String> full = jdbc.query("SELECT left(description_full, ?) FROM job_ads WHERE id = ?",
                (rs, i) -> rs.getString(1), MAX_DESCRIPTION_CHARS, ad.id());
        String text = String.join("\n", nz(ad.title()), nz(ad.excerpt()), full.isEmpty() ? "" : nz(full.get(0)));
        return new Preparation(ad.id(), ad.title(), ad.company(), ad.applicationStatus(), ad.interviewAt(),
                InterviewTopicSuggester.suggest(text));
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }

    private long userId(Authentication auth) {
        return users.findByUsername(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }
}
