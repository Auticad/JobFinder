package com.jobfinder.cvtailor;

import java.util.LinkedHashSet;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Controllo semplice e deterministico contro le invenzioni: i numeri (anni, percentuali, quantità) che compaiono nel CV
 * adattato ma non nei documenti del candidato. Non prova che il testo sia vero: segnala dove guardare per primo.
 */
final class FactCheck {

    static final int MAX_WARNINGS = 6;
    private static final Pattern NUMBER = Pattern.compile("\\d+(?:[.,]\\d+)*%?");

    private FactCheck() {}

    /** Numeri presenti in {@code output} e assenti da {@code sources}, nell'ordine in cui compaiono (al massimo {@link #MAX_WARNINGS}). */
    static java.util.List<String> newNumbers(String output, String... sources) {
        Set<String> known = new LinkedHashSet<>();
        for (String s : sources) {
            if (s == null) continue;
            Matcher m = NUMBER.matcher(s);
            while (m.find()) known.add(key(m.group()));
        }
        Set<String> found = new LinkedHashSet<>();
        Matcher m = NUMBER.matcher(output == null ? "" : output);
        while (m.find() && found.size() < MAX_WARNINGS) {
            String num = m.group().replaceAll("[.,]+$", "");
            if (!known.contains(key(num))) found.add(num);
        }
        return java.util.List.copyOf(found);
    }

    /** Cifre e simbolo di percentuale: «1.000» e «1000» sono lo stesso numero. */
    private static String key(String num) {
        return num.replaceAll("[^0-9%]", "");
    }
}
