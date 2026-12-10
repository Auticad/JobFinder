package com.jobfinder.ranking;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Legge la retribuzione scritta in forma libera nell'annuncio e la porta a euro all'anno, ma solo quando è chiara.
 * <p>
 * Le fonti scrivono cose molto diverse ("30.000 - 40.000", "EUR 28000 all'anno", "€ 12 all'ora", "$80k"): nel dubbio
 * il risultato è vuoto e il criterio resta "non valutabile", invece di inventare una cifra. Non distingue lordo e netto.
 * Si legge solo in euro; ore, giorni e settimane non si convertono; un importo senza periodo conta come annuo solo se
 * da 10.000 in su (sotto potrebbe essere mensile: si preferisce non indovinare).
 */
final class SalaryParser {

    /** Retribuzione annua in euro, con la spiegazione di come è stata ricavata. */
    record Annual(double min, double max, String how) {}

    private static final Pattern NUMBER = Pattern.compile("(\\d{1,3}(?:[.,]\\d{3})+|\\d+(?:[.,]\\d+)?)\\s*(k\\b)?");
    private static final Pattern FOREIGN_CURRENCY = Pattern.compile("[$£]|\\b(usd|gbp|chf|sek|pln|dollar|dollari|sterline)\\b");
    private static final Pattern HOURLY = Pattern.compile("\\b(ora|orari[oa]|hour|hourly|hr)\\b|/\\s*h\\b|all'ora|per hour");
    private static final Pattern DAILY_WEEKLY = Pattern.compile("\\b(giorno|giornalier[oa]|day|daily|settimana|settimanale|week|weekly)\\b");
    private static final Pattern MONTHLY = Pattern.compile("\\b(mese|mensil[ei]|month|monthly)\\b|/\\s*mo\\b");
    private static final Pattern ANNUAL = Pattern.compile("\\b(anno|annu[oi]|annuale|annual|year|yearly|ral|p\\.a\\.)\\b");
    private static final double MAX_PLAUSIBLE = 1_000_000;

    private SalaryParser() {}

    static Optional<Annual> parse(String text) {
        if (text == null || text.isBlank()) return Optional.empty();
        String t = text.toLowerCase(Locale.ROOT);
        if (FOREIGN_CURRENCY.matcher(t).find() || HOURLY.matcher(t).find() || DAILY_WEEKLY.matcher(t).find()) {
            return Optional.empty();
        }
        List<Double> numbers = numbers(t);
        if (numbers.isEmpty() || numbers.size() > 2) return Optional.empty();
        double a = numbers.get(0);
        double b = numbers.size() == 2 ? numbers.get(1) : a;
        double min = Math.min(a, b);
        double max = Math.max(a, b);

        double factor;
        String how;
        if (MONTHLY.matcher(t).find()) {
            factor = 12;
            how = "importo mensile moltiplicato per 12";
        } else if (ANNUAL.matcher(t).find()) {
            factor = 1;
            how = "importo annuo";
        } else if (max >= 10_000) {
            factor = 1;
            how = "importo senza periodo, considerato annuo";
        } else {
            return Optional.empty();
        }
        min *= factor;
        max *= factor;
        if (min <= 0 || max > MAX_PLAUSIBLE || max < 1_000) return Optional.empty();
        return Optional.of(new Annual(min, max, how));
    }

    private static List<Double> numbers(String t) {
        List<Double> out = new ArrayList<>();
        Matcher m = NUMBER.matcher(t);
        while (m.find()) {
            String raw = m.group(1);
            boolean thousands = m.group(2) != null;
            double v;
            if (raw.matches("\\d{1,3}([.,]\\d{3})+")) {
                v = Double.parseDouble(raw.replaceAll("[.,]", ""));
            } else {
                v = Double.parseDouble(raw.replace(',', '.'));
            }
            if (thousands) v *= 1000;
            out.add(v);
        }
        return out;
    }
}
