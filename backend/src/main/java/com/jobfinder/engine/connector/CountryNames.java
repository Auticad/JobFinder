package com.jobfinder.engine.connector;

import java.util.*;
import java.util.regex.Pattern;

import static com.jobfinder.engine.connector.TextUtils.normalize;

/**
 * Nomi dei paesi europei in più lingue (italiano, inglese, tedesco, francese, spagnolo, olandese
 * e lingua locale), per riconoscere il paese nel testo della località di un annuncio.
 */
public final class CountryNames {

    public static final List<String> EUROPE = List.of(
            "IT", "AT", "BE", "BG", "CY", "HR", "DK", "EE", "FI", "FR", "DE", "GR", "IE", "IS", "LV", "LT", "LU",
            "MT", "NO", "NL", "PL", "PT", "GB", "CZ", "RO", "SK", "SI", "ES", "SE", "CH", "HU");

    private static final Map<String, Set<String>> NAMES = new HashMap<>();

    private static final Map<String, List<String>> CITIES = Map.ofEntries(
            Map.entry("AT", List.of("Wien", "Vienna", "Graz", "Linz", "Salzburg", "Innsbruck")),
            Map.entry("BE", List.of("Brussels", "Bruxelles", "Brussel", "Antwerp", "Antwerpen", "Ghent", "Gent", "Liège")),
            Map.entry("BG", List.of("Sofia", "Plovdiv", "Varna")),
            Map.entry("CY", List.of("Nicosia", "Limassol")),
            Map.entry("HR", List.of("Zagreb", "Split")),
            Map.entry("DK", List.of("Copenhagen", "København", "Aarhus")),
            Map.entry("EE", List.of("Tallinn", "Tartu")),
            Map.entry("FI", List.of("Helsinki", "Espoo", "Tampere")),
            Map.entry("FR", List.of("Paris", "Lyon", "Marseille", "Toulouse", "Nantes", "Lille", "Bordeaux",
                    "Strasbourg", "Montpellier", "Rennes", "Grenoble", "Le Mans", "Angers", "Sophia Antipolis")),
            Map.entry("GR", List.of("Athens", "Athina", "Thessaloniki")),
            Map.entry("IE", List.of("Dublin", "Cork", "Galway")),
            Map.entry("IS", List.of("Reykjavik", "Reykjavík")),
            Map.entry("IT", List.of("Rome", "Milan", "Turin", "Naples", "Florence", "Venice", "Genoa", "Bologna")),
            Map.entry("LV", List.of("Riga")),
            Map.entry("LT", List.of("Vilnius", "Kaunas")),
            Map.entry("MT", List.of("Valletta", "Sliema")),
            Map.entry("NO", List.of("Oslo", "Bergen", "Trondheim")),
            Map.entry("NL", List.of("Amsterdam", "Rotterdam", "Utrecht", "Eindhoven", "The Hague", "Den Haag", "Leiden")),
            Map.entry("PL", List.of("Warsaw", "Warszawa", "Krakow", "Kraków", "Wroclaw", "Wrocław", "Gdansk", "Gdańsk", "Poznan", "Poznań")),
            Map.entry("PT", List.of("Lisbon", "Lisboa", "Porto", "Braga")),
            Map.entry("GB", List.of("London", "Manchester", "Edinburgh", "Birmingham", "Glasgow", "Bristol", "Cambridge", "Oxford")),
            Map.entry("CZ", List.of("Prague", "Praha", "Brno")),
            Map.entry("RO", List.of("Bucharest", "București", "Cluj-Napoca", "Cluj", "Iasi", "Iași", "Timisoara", "Timișoara")),
            Map.entry("SK", List.of("Bratislava", "Kosice", "Košice")),
            Map.entry("SI", List.of("Ljubljana", "Maribor")),
            Map.entry("ES", List.of("Madrid", "Barcelona", "Valencia", "Seville", "Sevilla", "Malaga", "Málaga", "Bilbao")),
            Map.entry("SE", List.of("Stockholm", "Gothenburg", "Göteborg", "Malmö", "Malmo")),
            Map.entry("CH", List.of("Zurich", "Zürich", "Geneva", "Genève", "Genf", "Basel", "Bern", "Lausanne", "Lugano")),
            Map.entry("HU", List.of("Budapest", "Debrecen")));

    static {
        List<Locale> langs = List.of(Locale.ITALIAN, Locale.ENGLISH, Locale.GERMAN, Locale.FRENCH,
                Locale.of("es"), Locale.of("nl"));
        for (String code : EUROPE) {
            Set<String> names = new LinkedHashSet<>();
            Locale country = Locale.of("", code);
            langs.forEach(l -> names.add(normalize(country.getDisplayCountry(l))));
            // nome nella lingua del paese (es. Nederland, Österreich, Polska)
            for (Locale l : Locale.getAvailableLocales()) {
                if (code.equals(l.getCountry()) && !l.getLanguage().isEmpty()) {
                    names.add(normalize(country.getDisplayCountry(l)));
                }
            }
            names.removeIf(n -> n.length() < 4);
            NAMES.put(code, names);
        }
        // principali città, spesso indicate negli annunci al posto del paese
        CITIES.forEach((code, cities) -> cities.forEach(c -> NAMES.get(code).add(normalize(c))));
        NAMES.get("GB").addAll(List.of("uk", "england", "scotland", "wales", "great britain"));
        NAMES.get("NL").addAll(List.of("holland", "the netherlands"));
        NAMES.get("CZ").addAll(List.of("czechia", "czech republic"));
    }

    private CountryNames() {}

    /** Nomi del paese (normalizzati, senza accenti). */
    public static Set<String> namesOf(String code) {
        return NAMES.getOrDefault(code, Set.of());
    }

    /** Paese citato nel testo, oppure null se nessuno o se il testo ne cita più di uno. */
    public static String detect(String text) {
        String t = normalize(text);
        if (t.isBlank()) return null;
        String found = null;
        for (Map.Entry<String, Set<String>> e : NAMES.entrySet()) {
            for (String name : e.getValue()) {
                if (Pattern.compile("(?<![\\p{L}\\p{N}])" + Pattern.quote(name) + "(?![\\p{L}\\p{N}])").matcher(t).find()) {
                    if (found != null && !found.equals(e.getKey())) return null;
                    found = e.getKey();
                    break;
                }
            }
        }
        return found;
    }
}
