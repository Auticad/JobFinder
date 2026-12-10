package com.jobfinder.ranking;

import com.jobfinder.evaluation.TermMatcher;
import com.jobfinder.robot.ContractType;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Riconosce il tipo di contratto dalle parole dell'annuncio, a parole intere. Elenco volutamente corto: una parola non
 * elencata non si riconosce, e in quel caso il criterio resta "non valutabile" invece di dare un esito sbagliato.
 */
final class ContractFamilies {

    static final Map<ContractType, List<String>> WORDS = Map.of(
            ContractType.PERMANENT, List.of("indeterminato", "permanent"),
            ContractType.FIXED_TERM, List.of("determinato", "a termine", "fixed term", "temporary"),
            ContractType.INTERNSHIP, List.of("stage", "tirocinio", "internship", "intern"),
            ContractType.APPRENTICESHIP, List.of("apprendistato", "apprenticeship"),
            ContractType.FREELANCE, List.of("partita iva", "p.iva", "freelance", "libero professionista", "autonomo"));

    private ContractFamilies() {}

    /** I tipi di contratto nominati nel testo. */
    static Set<ContractType> in(String text) {
        Set<ContractType> out = EnumSet.noneOf(ContractType.class);
        if (text == null || text.isBlank()) return out;
        TermMatcher m = new TermMatcher(text);
        WORDS.forEach((type, words) -> {
            if (m.findAny(words).isPresent()) out.add(type);
        });
        return out;
    }

    static String label(ContractType t) {
        return switch (t) {
            case PERMANENT -> "tempo indeterminato";
            case FIXED_TERM -> "tempo determinato";
            case INTERNSHIP -> "stage o tirocinio";
            case APPRENTICESHIP -> "apprendistato";
            case FREELANCE -> "partita IVA o collaborazione";
        };
    }
}
