package com.jobfinder.letters;

import com.jobfinder.user.UserRepository;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

import java.util.List;

/** Lettere di presentazione dell'utente loggato: ogni operazione vale solo per le sue lettere. */
@RestController
@RequestMapping("/api/letters")
public class LetterController {

    public record UpdateRequest(@NotNull String content) {}

    private final LetterService letters;
    private final UserRepository users;

    public LetterController(LetterService letters, UserRepository users) {
        this.letters = letters;
        this.users = users;
    }

    @GetMapping
    public List<LetterService.Letter> list(Authentication auth, @RequestParam(required = false) Long adId) {
        return letters.list(userId(auth), adId);
    }

    @PostMapping
    public ResponseEntity<LetterService.Letter> generate(Authentication auth, @RequestBody LetterService.GenerateRequest body) {
        return ResponseEntity.status(HttpStatus.CREATED).body(letters.generate(auth.getName(), body));
    }

    @GetMapping("/{id}")
    public LetterService.Letter get(Authentication auth, @PathVariable long id) {
        return letters.get(userId(auth), id);
    }

    @PutMapping("/{id}")
    public LetterService.Letter update(Authentication auth, @PathVariable long id, @RequestBody UpdateRequest body) {
        return letters.update(userId(auth), id, body.content());
    }

    @DeleteMapping("/{id}")
    public ResponseEntity<Void> delete(Authentication auth, @PathVariable long id) {
        letters.delete(userId(auth), id);
        return ResponseEntity.noContent().build();
    }

    private long userId(Authentication auth) {
        return users.findByUsername(auth.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato")).getId();
    }
}
