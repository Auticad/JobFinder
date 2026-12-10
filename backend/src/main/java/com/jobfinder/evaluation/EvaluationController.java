package com.jobfinder.evaluation;

import com.jobfinder.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Valutazioni del CV dell'utente loggato: ogni operazione vale solo per le sue valutazioni e il suo CV. */
@RestController
@RequestMapping("/api/evaluations")
public class EvaluationController {

    public record CreateRequest(Long adId) {}

    private final EvaluationService evaluations;
    private final UserRepository users;

    public EvaluationController(EvaluationService evaluations, UserRepository users) {
        this.evaluations = evaluations;
        this.users = users;
    }

    @GetMapping
    public List<EvaluationService.Evaluation> list(Authentication auth, @RequestParam(required = false) Long adId) {
        return evaluations.list(userId(auth), adId);
    }

    /** Controlli di leggibilità del CV corrente: nessuna IA, nessun invio all'esterno. */
    @GetMapping("/readability")
    public EvaluationService.ReadabilityResult readability(Authentication auth) {
        return evaluations.readability(userId(auth));
    }

    @PostMapping
    public ResponseEntity<EvaluationService.Evaluation> create(Authentication auth, @RequestBody CreateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(evaluations.evaluate(auth.getName(), body == null ? null : body.adId()));
    }

    @GetMapping("/{id}")
    public EvaluationService.Evaluation get(Authentication auth, @PathVariable long id) {
        return evaluations.get(userId(auth), id);
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Authentication auth, @PathVariable long id) {
        evaluations.delete(userId(auth), id);
        return ResponseEntity.noContent().build();
    }

    private long userId(Authentication auth) {
        return users.findByUsername(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }
}
