package com.jobfinder.ai;

import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

/** Stato e consenso per le funzioni con IA. Le funzioni vere (lettere, valutazione) arrivano nelle fasi successive. */
@RestController
@RequestMapping("/api/ai")
public class AiController {

    public record ConsentRequest(@NotNull(message = "Indica se acconsenti o no") Boolean granted) {}

    private final AiService ai;
    private final UserRepository users;

    public AiController(AiService ai, UserRepository users) {
        this.ai = ai;
        this.users = users;
    }

    @GetMapping("/status")
    public AiService.Status status(Authentication authentication) {
        return ai.status(userId(authentication));
    }

    @PutMapping("/consent")
    public AiService.Status consent(Authentication authentication, @Valid @RequestBody ConsentRequest req) {
        long id = userId(authentication);
        if (req.granted()) ai.grantConsent(id);
        else ai.revokeConsent(id);
        return ai.status(id);
    }

    private long userId(Authentication authentication) {
        User u = users.findByUsername(authentication.getName())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
        return u.getId();
    }
}
