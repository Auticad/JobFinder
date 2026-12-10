package com.jobfinder.ranking;

import com.jobfinder.ranking.RankingService.SettingsView;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/**
 * Impostazioni della classifica delle offerte (Fase 6). L'elenco ordinato è {@code GET /api/ads?sort=score} e la
 * spiegazione di un solo annuncio è {@code GET /api/ads/{id}/score}.
 */
@RestController
@RequestMapping("/api/ranking")
public class RankingController {

    /** weights: peso 0-5 per id di criterio (SKILLS, ROLE, ...); quelli omessi restano invariati. */
    public record SettingsRequest(Map<String, Integer> weights, List<String> wantedContracts, Integer minSalaryYear) {}

    private final RankingService service;

    public RankingController(RankingService service) {
        this.service = service;
    }

    @GetMapping("/settings")
    public SettingsView settings(Authentication auth) {
        return service.settings(auth.getName());
    }

    @PutMapping("/settings")
    public SettingsView save(Authentication auth, @RequestBody SettingsRequest in) {
        return service.saveSettings(auth.getName(), in.weights(), in.wantedContracts(), in.minSalaryYear());
    }
}
