package com.jobfinder.evaluation;

import com.jobfinder.evaluation.Coverage.RequirementResult;

import java.util.ArrayList;
import java.util.List;

/**
 * Consigli generati dal programma, non dall'IA: ognuno nasce da un fatto verificabile e indica il punto da cui
 * nasce, cioè la frase dell'annuncio (requisito) oppure ciò che è stato letto nel CV (leggibilità).
 * Nessun consiglio invita a scrivere ciò che il candidato non ha: lo dice esplicitamente.
 */
public final class Suggestions {

    static final int MAX = 12;

    /** kind: READABILITY_FAIL, MISSING_MUST, IN_PROFILE, READABILITY_WARN, MISSING_NICE. */
    public record Suggestion(String kind, String title, String text, String adQuote, String evidence) {}

    private Suggestions() {}

    static List<Suggestion> build(List<RequirementResult> requirements, CvReadability.Report readability) {
        List<Suggestion> out = new ArrayList<>();
        for (CvReadability.Check c : readability.checks()) {
            if (CvReadability.FAIL.equals(c.status())) {
                out.add(new Suggestion("READABILITY_FAIL", c.label(), c.advice(), null, c.evidence()));
            }
        }
        for (RequirementResult r : requirements) {
            if (Coverage.MISSING.equals(r.status()) && "MUST".equals(r.type())) {
                out.add(new Suggestion("MISSING_MUST", r.label(),
                        "L'annuncio lo richiede e nel CV non compare nessuna di queste forme: " + String.join(", ", r.terms())
                                + ". Se lo possiedi, scrivilo in modo esplicito: nella sezione Competenze e dentro l'esperienza in cui l'hai usato, con le stesse parole dell'annuncio. "
                                + "Se non lo possiedi, non scriverlo.",
                        r.quote(), null));
            }
        }
        for (RequirementResult r : requirements) {
            if (Coverage.IN_PROFILE.equals(r.status())) {
                out.add(new Suggestion("IN_PROFILE", r.label(),
                        "Compare nel tuo profilo («" + r.matchedTerm() + "») ma non nel CV. Se è corretto, riportalo anche nel CV: chi legge il CV non vede il profilo.",
                        r.quote(), r.profileSnippet()));
            }
        }
        for (CvReadability.Check c : readability.checks()) {
            if (CvReadability.WARN.equals(c.status())) {
                out.add(new Suggestion("READABILITY_WARN", c.label(), c.advice(), null, c.evidence()));
            }
        }
        for (RequirementResult r : requirements) {
            if (Coverage.MISSING.equals(r.status()) && "NICE".equals(r.type())) {
                out.add(new Suggestion("MISSING_NICE", r.label(),
                        "È indicato come gradito e nel CV non compare (" + String.join(", ", r.terms())
                                + "). Se lo possiedi, vale la pena citarlo; se non lo possiedi, non è un ostacolo dichiarato.",
                        r.quote(), null));
            }
        }
        // l'ordine di inserimento è già per priorità; si limita il numero per non sommergere chi legge
        return out.size() <= MAX ? out : new ArrayList<>(out.subList(0, MAX));
    }
}
