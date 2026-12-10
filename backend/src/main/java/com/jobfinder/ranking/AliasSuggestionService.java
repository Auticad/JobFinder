package com.jobfinder.ranking;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdDtos.AdSearchQuery;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.candidate.CandidateProfileService;
import com.jobfinder.candidate.SkillTerms;
import com.jobfinder.evaluation.TermMatcher;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Suggerisce alias per le competenze del profilo, <b>senza IA e senza inviare nulla all'esterno</b>.
 * <p>
 * Si parte da forme alternative note (una piccola tabella di sinonimi e il nome scritto in un'unica parola, per esempio
 * «PowerBI») e si propone un alias solo se compare davvero negli annunci dell'utente <i>e</i> fa trovare la competenza in
 * almeno un annuncio in cui oggi non risulta trovata. Ogni suggerimento porta il numero di annunci e un brano di esempio:
 * è una proposta da accettare o ignorare, non una modifica.
 */
@Service
public class AliasSuggestionService {

    /** Gruppi di forme equivalenti: se il profilo ne contiene una, le altre sono candidate. Solo forme poco ambigue. */
    static final List<List<String>> GROUPS = List.of(
            List.of("JavaScript", "JS"),
            List.of("TypeScript", "TS"),
            List.of("Node.js", "NodeJS", "Node js"),
            List.of("PostgreSQL", "Postgres"),
            List.of("SQL Server", "MSSQL", "Microsoft SQL Server"),
            List.of("Power BI", "PowerBI", "Microsoft Power BI"),
            List.of("Excel", "Microsoft Excel"),
            List.of("Machine Learning", "ML", "Apprendimento automatico"),
            List.of("Intelligenza artificiale", "Artificial Intelligence", "AI", "IA"),
            List.of("Kubernetes", "K8s"),
            List.of("Amazon Web Services", "AWS"),
            List.of("Google Cloud Platform", "GCP", "Google Cloud"),
            List.of("Azure", "Microsoft Azure"),
            List.of("Spring Boot", "SpringBoot"),
            List.of("React", "React.js", "ReactJS"),
            List.of("Vue", "Vue.js", "VueJS"),
            List.of("Angular", "AngularJS"),
            List.of("C#", "C Sharp", "CSharp"),
            List.of(".NET", "dotnet", "Dot Net"),
            List.of("CI/CD", "Continuous Integration", "CI CD"),
            List.of("Business Intelligence", "BI"),
            List.of("Analisi dei dati", "Data Analysis", "Data Analytics", "Analisi dati"),
            List.of("Visual Studio Code", "VS Code", "VSCode"),
            List.of("Elasticsearch", "Elastic Search"),
            List.of("MongoDB", "Mongo DB"),
            List.of("MySQL", "My SQL"),
            List.of("GitHub Actions", "Github Actions"),
            List.of("Data Warehouse", "DWH", "Datawarehouse"),
            List.of("ETL", "Extract Transform Load"),
            List.of("Gestione del progetto", "Project Management"));

    /** Quanti suggerimenti al massimo per competenza. */
    static final int MAX_PER_SKILL = 3;

    public record Suggestion(String skill, String alias, int newAds, int totalAds, String example) {}

    public record Result(int adsAnalyzed, List<Suggestion> suggestions, List<String> notes) {}

    private final AdSearchService ads;
    private final CandidateProfileService profiles;
    private final NamedParameterJdbcTemplate jdbc;
    private final int maxAds;

    public AliasSuggestionService(AdSearchService ads, CandidateProfileService profiles, NamedParameterJdbcTemplate jdbc,
                                  @Value("${app.ranking.max-ads:1000}") int maxAds) {
        this.ads = ads;
        this.profiles = profiles;
        this.jdbc = jdbc;
        this.maxAds = Math.max(1, maxAds);
    }

    public Result suggest(String username) {
        long userId = ads.userId(username);
        List<String> skills = profiles.get(userId).skills();
        List<String> notes = new ArrayList<>();
        if (skills.isEmpty()) {
            return new Result(0, List.of(), List.of("Nel profilo non hai ancora indicato competenze."));
        }
        List<AdItem> items = ads.candidates(username, new AdSearchQuery(null, null, null, null, null, null, "active", null, 0, 1), maxAds).items();
        if (items.isEmpty()) {
            return new Result(0, List.of(), List.of("Non ci sono annunci su cui cercare: i suggerimenti nascono dagli annunci che vedi."));
        }
        List<Long> ids = items.stream().map(AdItem::id).toList();
        Map<Long, String> bodies = new HashMap<>();
        jdbc.query("SELECT id, left(COALESCE(description_full, description_excerpt, ''), 6000) AS t FROM job_ads WHERE id IN (:ids)",
                new MapSqlParameterSource("ids", ids), rs -> {
                    bodies.put(rs.getLong("id"), rs.getString("t"));
                });
        List<TermMatcher> matchers = new ArrayList<>(items.size());
        for (AdItem a : items) {
            matchers.add(new TermMatcher((a.title() == null ? "" : a.title()) + "\n" + bodies.getOrDefault(a.id(), "")));
        }

        List<Suggestion> out = new ArrayList<>();
        for (String item : skills) {
            List<String> forms = SkillTerms.all(item);
            if (forms.isEmpty()) continue;
            int room = SkillTerms.MAX_ALIASES - (forms.size() - 1);
            if (room <= 0) continue;
            // annunci in cui la competenza oggi NON risulta trovata (con nome e alias già scritti)
            List<Integer> missing = new ArrayList<>();
            for (int i = 0; i < matchers.size(); i++) {
                final int idx = i;
                if (forms.stream().noneMatch(f -> matchers.get(idx).find(f).isPresent())) missing.add(i);
            }
            List<Suggestion> mine = new ArrayList<>();
            for (String candidate : candidates(forms)) {
                int gain = 0;
                int total = 0;
                String example = null;
                for (int i = 0; i < matchers.size(); i++) {
                    var hit = matchers.get(i).find(candidate);
                    if (hit.isPresent()) {
                        total++;
                        if (missing.contains(i)) {
                            gain++;
                            if (example == null) example = hit.get().snippet();
                        }
                    }
                }
                if (gain > 0) mine.add(new Suggestion(forms.get(0), candidate, gain, total, example));
            }
            mine.sort(Comparator.comparingInt(Suggestion::newAds).reversed().thenComparing(Suggestion::alias));
            out.addAll(mine.subList(0, Math.min(Math.min(MAX_PER_SKILL, room), mine.size())));
        }
        if (out.isEmpty()) {
            notes.add("Nessun suggerimento: negli annunci non compaiono varianti note delle tue competenze che oggi non vengono trovate.");
        }
        notes.add("I suggerimenti vengono da una tabella di varianti note e da quanto compare nei tuoi annunci; non usano l'IA e non inviano nulla all'esterno. "
                + "Un alias ambiguo (una sigla breve) può far trovare la competenza dove non c'entra: controlla l'esempio prima di accettare.");
        return new Result(items.size(), out, notes);
    }

    /** Le forme candidate per una competenza: nome in un'unica parola e forme equivalenti note, senza quelle che già ci sono. */
    static List<String> candidates(List<String> forms) {
        Set<String> have = forms.stream().map(AliasSuggestionService::key).collect(Collectors.toCollection(LinkedHashSet::new));
        Map<String, String> out = new LinkedHashMap<>();
        for (String form : forms) {
            // il nome scritto in un'unica parola («Power BI» → «PowerBI»)
            List<TermMatcher.Token> toks = TermMatcher.tokenize(form);
            if (toks.size() >= 2) {
                String joined = form.replaceAll("[^\\p{L}\\p{N}+#]", "");
                if (joined.length() >= 3) out.putIfAbsent(key(joined), joined);
            }
            for (List<String> group : GROUPS) {
                if (group.stream().anyMatch(g -> key(g).equals(key(form)))) {
                    for (String g : group) out.putIfAbsent(key(g), g);
                }
            }
        }
        return out.entrySet().stream().filter(e -> !have.contains(e.getKey())).map(Map.Entry::getValue).toList();
    }

    /** Chiave di confronto: le parole come le vede il confronto del programma (senza maiuscole né separatori). */
    private static String key(String s) {
        return TermMatcher.tokenize(s).stream().map(TermMatcher.Token::text).collect(Collectors.joining(" ")).toLowerCase(Locale.ROOT);
    }
}
