package com.jobfinder.ranking;

import com.jobfinder.ranking.RankingService.CheckResult;
import com.jobfinder.ranking.SemanticService.RefreshResult;
import com.jobfinder.ranking.SemanticService.Status;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Affinità semantica (Fase 7, facoltativa). Il calcolo dei vettori parte solo da {@code POST refresh}, mai da una lettura.
 */
@RestController
@RequestMapping("/api/ranking/semantic")
public class SemanticController {

    public record ConsentRequest(Boolean granted) {}

    private final SemanticService service;
    private final RankingService ranking;

    public SemanticController(SemanticService service, RankingService ranking) {
        this.service = service;
        this.ranking = ranking;
    }

    @GetMapping("/status")
    public Status status(Authentication auth) {
        return service.status(auth.getName());
    }

    @PutMapping("/consent")
    public Status consent(Authentication auth, @RequestBody ConsentRequest in) {
        return service.setConsent(auth.getName(), Boolean.TRUE.equals(in.granted()));
    }

    @PostMapping("/refresh")
    public RefreshResult refresh(Authentication auth) {
        return service.refresh(auth.getName());
    }

    @GetMapping("/check")
    public CheckResult check(Authentication auth) {
        return ranking.check(auth.getName());
    }
}
