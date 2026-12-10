package com.jobfinder.ranking;

import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/candidate/skills")
public class AliasSuggestionController {

    private final AliasSuggestionService service;

    public AliasSuggestionController(AliasSuggestionService service) {
        this.service = service;
    }

    /** Alias proposti per le competenze del profilo; non modifica nulla. */
    @GetMapping("/alias-suggestions")
    public AliasSuggestionService.Result suggestions(Authentication auth) {
        return service.suggest(auth.getName());
    }
}
