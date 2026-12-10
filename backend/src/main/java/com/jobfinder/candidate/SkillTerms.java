package com.jobfinder.candidate;

import java.util.ArrayList;
import java.util.List;

/**
 * Una competenza del profilo può avere degli alias, scritti dopo il separatore {@code |}:
 * {@code "Power BI | PowerBI | Microsoft Power BI"}. La prima voce è il nome della competenza; le altre sono le forme
 * con cui può comparire in un annuncio. Gli alias servono solo al confronto locale (classifica e valutazione del CV):
 * ai servizi di IA si invia solo il nome.
 */
public final class SkillTerms {

    public static final char SEPARATOR = '|';
    /** Alias per competenza, oltre al nome. */
    public static final int MAX_ALIASES = 6;

    private SkillTerms() {}

    /** Il nome della competenza (prima del separatore). */
    public static String name(String item) {
        List<String> parts = parts(item);
        return parts.isEmpty() ? "" : parts.get(0);
    }

    /** Gli alias, senza il nome. */
    public static List<String> aliases(String item) {
        List<String> parts = parts(item);
        return parts.size() <= 1 ? List.of() : List.copyOf(parts.subList(1, parts.size()));
    }

    /** Nome e alias: tutte le forme da cercare. */
    public static List<String> all(String item) {
        return parts(item);
    }

    /** Solo i nomi, per ciò che esce dal portale. */
    public static List<String> names(List<String> items) {
        List<String> out = new ArrayList<>();
        if (items == null) return out;
        for (String it : items) {
            String n = name(it);
            if (!n.isEmpty()) out.add(n);
        }
        return out;
    }

    /** Tutte le forme di tutte le competenze, per il testo del profilo che resta nel portale. */
    public static List<String> allTerms(List<String> items) {
        List<String> out = new ArrayList<>();
        if (items == null) return out;
        for (String it : items) out.addAll(all(it));
        return out;
    }

    private static List<String> parts(String item) {
        List<String> out = new ArrayList<>();
        if (item == null) return out;
        for (String p : item.split("\\|")) {
            String t = p.strip();
            if (!t.isEmpty()) out.add(t);
        }
        return out;
    }
}
