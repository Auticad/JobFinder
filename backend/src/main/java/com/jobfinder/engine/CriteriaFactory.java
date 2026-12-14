package com.jobfinder.engine;

import com.jobfinder.engine.connector.CountryNames;
import com.jobfinder.geo.Province;
import com.jobfinder.geo.ProvinceRepository;
import com.jobfinder.geo.Region;
import com.jobfinder.geo.RegionRepository;
import com.jobfinder.robot.SearchRobot;
import org.springframework.stereotype.Component;

import java.util.*;

import static com.jobfinder.engine.connector.TextUtils.normalize;

/** Costruisce i criteri di filtro a partire da un robot (da chiamare dentro una transazione). */
@Component
public class CriteriaFactory {

    private static final Set<String> STOPWORDS = Set.of(
            "di", "da", "del", "della", "e", "ed", "in", "per", "con", "il", "la", "lo", "le", "gli", "un", "una",
            "and", "or", "the", "of", "for", "with", "a", "an", "to", "m", "f", "w", "d");

    /** Nomi inglesi delle città italiane più comuni negli annunci internazionali. */
    private static final Map<String, List<String>> ENGLISH_ALIASES = Map.ofEntries(
            Map.entry("milano", List.of("milan")), Map.entry("roma", List.of("rome")),
            Map.entry("torino", List.of("turin")), Map.entry("napoli", List.of("naples")),
            Map.entry("firenze", List.of("florence")), Map.entry("genova", List.of("genoa")),
            Map.entry("venezia", List.of("venice")), Map.entry("padova", List.of("padua")),
            Map.entry("mantova", List.of("mantua")), Map.entry("siracusa", List.of("syracuse")),
            Map.entry("bolzano", List.of("bozen")), Map.entry("verbano-cusio-ossola", List.of("verbania")),
            Map.entry("monza e della brianza", List.of("monza")));

    private final RegionRepository regions;
    private final ProvinceRepository provinces;

    public CriteriaFactory(RegionRepository regions, ProvinceRepository provinces) {
        this.regions = regions;
        this.provinces = provinces;
    }

    public SearchCriteria build(SearchRobot r) {
        List<String> tokens = Arrays.stream(normalize(r.getKeywords()).split("[^\\p{L}\\p{N}+#.]+"))
                .map(t -> t.replaceAll("^\\.+|\\.+$", ""))
                .filter(t -> t.length() >= 2 && !STOPWORDS.contains(t))
                .distinct().toList();

        List<String> excluded = r.getExcludedKeywords() == null ? List.of()
                : Arrays.stream(r.getExcludedKeywords().split(","))
                        .map(s -> normalize(s).trim()).filter(s -> !s.isEmpty()).toList();

        String countryCode = r.getCountry() != null ? r.getCountry().getCode() : null;
        Set<String> countryNames = new LinkedHashSet<>();
        if (countryCode != null) {
            countryNames.add(normalize(r.getCountry().getName()));
            countryNames.addAll(CountryNames.namesOf(countryCode));
        }

        Set<String> places = new LinkedHashSet<>();
        boolean belowCountry = false;
        if (r.getProvince() != null) {
            belowCountry = true;
            addPlace(places, r.getProvince().getName());
        } else if (r.getRegion() != null) {
            belowCountry = true;
            addPlace(places, r.getRegion().getName());
            for (Province p : provinces.findByRegionIdOrderByNameAsc(r.getRegion().getId())) addPlace(places, p.getName());
        } else if (countryCode != null) {
            for (Region reg : regions.findByCountryCodeOrderByNameAsc(countryCode)) {
                addPlace(places, reg.getName());
                for (Province p : provinces.findByRegionIdOrderByNameAsc(reg.getId())) addPlace(places, p.getName());
            }
        }

        return new SearchCriteria(tokens, excluded, countryCode, countryNames, places, belowCountry,
                r.getRemoteOption(), r.getContractType());
    }

    /** Aggiunge il nome completo, le parti dei nomi composti (es. Forlì-Cesena) e gli alias inglesi. */
    private static void addPlace(Set<String> places, String name) {
        String n = normalize(name);
        places.add(n);
        for (String part : n.split("-| e ")) {
            part = part.trim();
            if (part.length() >= 4) places.add(part);
        }
        ENGLISH_ALIASES.getOrDefault(n, List.of()).forEach(places::add);
    }
}
