package com.jobfinder.ads;

import com.jobfinder.ads.AdDtos.*;
import com.jobfinder.ranking.RankingService;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/ads")
public class AdController {

    private final AdSearchService service;
    private final AdStateService states;
    private final RankingService ranking;

    public AdController(AdSearchService service, AdStateService states, RankingService ranking) {
        this.service = service;
        this.states = states;
        this.ranking = ranking;
    }

    /**
     * Ricerca negli annunci trovati dai robot dell'utente.
     * sort: date (più recenti), relevance (pertinenza al testo cercato), found (ultimi trovati), status (candidature),
     * score (punteggio personale, con la spiegazione di ogni annuncio nel campo "scores").
     */
    @GetMapping
    public AdPage search(Authentication auth,
                         @RequestParam(required = false) String q,
                         @RequestParam(required = false) Long robotId,
                         @RequestParam(required = false) String source,
                         @RequestParam(required = false) Integer days,
                         @RequestParam(required = false) Boolean remote,
                         @RequestParam(required = false) String location,
                         @RequestParam(required = false) String state,
                         @RequestParam(defaultValue = "false") boolean onlyNew,
                         @RequestParam(defaultValue = "date") String sort,
                         @RequestParam(defaultValue = "0") int page,
                         @RequestParam(defaultValue = "20") int size) {
        AdSearchQuery query = new AdSearchQuery(q, robotId, source, days, remote, location,
                onlyNew && (state == null || state.isBlank()) ? "new" : state, sort, page, size);
        return "score".equals(sort) ? ranking.search(auth.getName(), query) : service.search(auth.getName(), query);
    }

    /** Numero di annunci per stato (Tutti, Nuovi, Salvati, Candidature, Scartati). */
    @GetMapping("/counts")
    public AdCounts counts(Authentication auth) {
        return service.counts(auth.getName());
    }

    /** Cambia lo stato personale dell'annuncio (visto, salvato, scartato, nota, candidatura). */
    @PatchMapping("/{id}/state")
    public AdItem updateState(Authentication auth, @PathVariable long id, @RequestBody AdStatePatch patch) {
        return states.update(auth.getName(), id, patch);
    }

    /** Segna come visti tutti gli annunci "nuovi" (eventualmente solo quelli di un robot). */
    @PostMapping("/mark-seen")
    public MarkSeenResult markAllSeen(Authentication auth, @RequestParam(required = false) Long robotId) {
        return new MarkSeenResult(states.markAllSeen(auth.getName(), robotId));
    }

    /** Il punteggio personale di un annuncio, con il contributo di ogni criterio. */
    @GetMapping("/{id}/score")
    public AdScore score(Authentication auth, @PathVariable long id) {
        return ranking.explain(auth.getName(), id);
    }

    @GetMapping("/{id}")
    public AdItem get(Authentication auth, @PathVariable long id) {
        return service.get(auth.getName(), id);
    }
}
