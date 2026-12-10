package com.jobfinder.evaluation;

import com.jobfinder.evaluation.RequirementParser.Requirement;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Confronto deterministico tra i requisiti dell'annuncio e i testi del candidato: nessuna IA, nessun punteggio
 * "magico". Per ogni requisito dice dove (se c'è) compare uno dei termini, con il brano di testo come prova.
 * Un requisito può essere nel CV, solo nel profilo (allora conviene scriverlo nel CV) o in nessuno dei due.
 * Limite: confronta la forma delle parole, non il livello né gli anni di esperienza.
 */
public final class Coverage {

    static final String COVERED = "COVERED";
    static final String IN_PROFILE = "IN_PROFILE";
    static final String MISSING = "MISSING";

    public record RequirementResult(String label, String type, String quote, List<String> terms, String status,
                             String matchedTerm, String cvSnippet, String profileSnippet) {}

    public record Summary(int mustTotal, int mustCovered, int mustInProfile, int mustMissing,
                   int niceTotal, int niceCovered, int niceInProfile, int niceMissing) {}

    private Coverage() {}

    static List<RequirementResult> evaluate(List<Requirement> requirements, String cvText, String profileText) {
        TermMatcher cv = new TermMatcher(cvText);
        TermMatcher profile = new TermMatcher(profileText);
        List<RequirementResult> out = new ArrayList<>();
        for (Requirement r : requirements) {
            Optional<TermMatcher.Hit> inCv = cv.findAny(r.terms());
            if (inCv.isPresent()) {
                out.add(new RequirementResult(r.label(), r.type(), r.quote(), r.terms(), COVERED,
                        inCv.get().term(), inCv.get().snippet(), null));
                continue;
            }
            Optional<TermMatcher.Hit> inProfile = profile.findAny(r.terms());
            if (inProfile.isPresent()) {
                out.add(new RequirementResult(r.label(), r.type(), r.quote(), r.terms(), IN_PROFILE,
                        inProfile.get().term(), null, inProfile.get().snippet()));
            } else {
                out.add(new RequirementResult(r.label(), r.type(), r.quote(), r.terms(), MISSING, null, null, null));
            }
        }
        return out;
    }

    static Summary summarize(List<RequirementResult> results) {
        int[] must = new int[3];
        int[] nice = new int[3];
        for (RequirementResult r : results) {
            int[] bucket = "MUST".equals(r.type()) ? must : nice;
            switch (r.status()) {
                case COVERED -> bucket[0]++;
                case IN_PROFILE -> bucket[1]++;
                default -> bucket[2]++;
            }
        }
        return new Summary(must[0] + must[1] + must[2], must[0], must[1], must[2],
                nice[0] + nice[1] + nice[2], nice[0], nice[1], nice[2]);
    }
}
