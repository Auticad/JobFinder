package com.jobfinder.interview;

import org.springframework.http.HttpStatus;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** Simulazione di colloquio: scelta delle domande, valutazione con IA di tutte le risposte e storico dei punteggi. */
@RestController
@RequestMapping("/api/interview/simulation")
public class SimulationController {

    public record StartRequest(String lang, String kind, List<String> topics, Integer level, Integer count, Boolean skipKnown) {}

    public record EvaluateRequest(String lang, List<SimulationService.AnswerIn> answers) {}

    private final SimulationService simulations;

    public SimulationController(SimulationService simulations) {
        this.simulations = simulations;
    }

    @PostMapping("/start")
    public SimulationService.Start start(Authentication auth, @RequestBody StartRequest body) {
        return simulations.start(auth.getName(), body.lang(), body.kind(), body.topics(), body.level(), body.count(), body.skipKnown());
    }

    /** Richiede IA attiva, consenso, quota e budget: una sola chiamata per tutta la simulazione. */
    @PostMapping("/evaluate")
    public SimulationService.Result evaluate(Authentication auth, @RequestBody EvaluateRequest body) {
        return simulations.evaluate(auth.getName(), body.lang(), body.answers());
    }

    @GetMapping
    public List<SimulationService.Entry> list(Authentication auth) {
        return simulations.list(auth.getName());
    }

    @GetMapping("/{id}")
    public SimulationService.Detail detail(Authentication auth, @PathVariable long id) {
        return simulations.detail(auth.getName(), id);
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    public void delete(Authentication auth, @PathVariable long id) {
        simulations.delete(auth.getName(), id);
    }
}
