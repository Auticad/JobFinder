package com.jobfinder.ranking;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdDtos.AdPage;
import com.jobfinder.ads.AdDtos.AdScore;
import com.jobfinder.ads.AdDtos.AdSearchQuery;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.ads.AdSearchService.Candidates;
import com.jobfinder.candidate.CandidateProfileService;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import com.jobfinder.robot.ContractType;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.EnumMap;
import java.util.LinkedHashSet;
import java.util.Set;

/**
 * Classifica delle offerte: calcola il punteggio degli annunci che rispettano i filtri e li ordina.
 * <p>
 * Il punteggio non si salva: deriva da profilo, preferenze e testo dell'annuncio, e si ricalcola a ogni richiesta, così
 * non può restare indietro rispetto a ciò che l'utente ha cambiato. Per tenere i tempi sotto controllo si classificano
 * al massimo {@code app.ranking.max-ads} annunci (i più recenti tra quelli che rispettano i filtri); gli altri si
 * contano e si dichiarano, non si nascondono.
 */
@Service
public class RankingService {

    /** Caratteri della descrizione letti per annuncio: oltre, di solito, non ci sono più requisiti. */
    static final int TEXT_CHARS = 6000;

    public record CriterionInfo(String id, String label, String description, int weight, boolean ready, String note) {}
    public record ContractOption(String id, String label) {}
    public record ProfileHints(int skills, List<String> roles, List<String> locations, String remotePreference) {}
    public record SettingsView(List<CriterionInfo> criteria, List<ContractOption> contractOptions,
                               List<String> wantedContracts, Integer minSalaryYear, ProfileHints profile, int maxAds) {}

    private final AdSearchService ads;
    private final CandidateProfileService profiles;
    private final RankingPrefsService prefs;
    private final NamedParameterJdbcTemplate jdbc;
    private final SemanticService semantic;
    private final int maxAds;

    public RankingService(AdSearchService ads, CandidateProfileService profiles, RankingPrefsService prefs,
                          NamedParameterJdbcTemplate jdbc, SemanticService semantic,
                          @Value("${app.ranking.max-ads:1000}") int maxAds) {
        this.semantic = semantic;
        this.ads = ads;
        this.profiles = profiles;
        this.prefs = prefs;
        this.jdbc = jdbc;
        this.maxAds = Math.max(1, maxAds);
    }

    private record Scored(AdItem ad, AdScorer.Result result) {}

    /** Gli annunci che rispettano i filtri, dal punteggio più alto; ogni annuncio della pagina porta la sua spiegazione. */
    public AdPage search(String username, AdSearchQuery q) {
        int size = Math.max(1, Math.min(q.size(), 100));
        int page = Math.max(0, q.page());
        long userId = ads.userId(username);

        Candidates c = ads.candidates(username, q, maxAds);
        Map<Long, String> texts = texts(c.items().stream().map(AdItem::id).toList());
        Profile profile = profiles.get(userId);
        RankingPrefs p = prefs.get(userId);
        LocalDate today = LocalDate.now();
        // i vettori si leggono dal database solo se il criterio è attivo: con peso 0 nessun costo e nessuna chiamata esterna
        SemanticService.Context sem = p.weight(Criterion.SEMANTIC) > 0
                ? semantic.context(username, c.items().stream().map(AdItem::id).toList()) : null;

        List<Scored> scored = new ArrayList<>(c.items().size());
        for (AdItem ad : c.items()) {
            scored.add(new Scored(ad, AdScorer.score(input(ad, texts.get(ad.id()), sem), profile, p, today)));
        }
        // ordinamento stabile: a parità di punteggio resta l'ordine per data (più recenti prima)
        scored.sort(Comparator.comparingDouble((Scored s) -> s.result().raw()).reversed());

        int from = (int) Math.min((long) page * size, scored.size());
        int to = Math.min(from + size, scored.size());
        List<AdItem> items = new ArrayList<>();
        Map<Long, AdScore> scores = new LinkedHashMap<>();
        for (Scored s : scored.subList(from, to)) {
            items.add(s.ad());
            scores.put(s.ad().id(), s.result().score());
        }
        int totalPages = (scored.size() + size - 1) / size;
        return new AdPage(items, page, size, scored.size(), totalPages, scores, Math.max(0, c.total() - scored.size()));
    }

    /** Il punteggio di un solo annuncio visibile all'utente, con la spiegazione. */
    public AdScore explain(String username, long adId) {
        AdItem ad = ads.get(username, adId);
        long userId = ads.userId(username);
        String text = texts(List.of(adId)).get(adId);
        RankingPrefs p = prefs.get(userId);
        // stessa distribuzione di riferimento della lista, così il dettaglio coincide con la posizione in classifica
        SemanticService.Context sem = p.weight(Criterion.SEMANTIC) > 0 ? semantic.context(username, List.of(adId)) : null;
        return AdScorer.score(input(ad, text, sem), profiles.get(userId), p, LocalDate.now()).score();
    }

    private static AdScorer.Input input(AdItem ad, String text, SemanticService.Context sem) {
        return new AdScorer.Input(ad.title(), ad.location(), ad.remote(), ad.salaryText(), ad.contractText(),
                ad.publishedAt(), text != null ? text : ad.excerpt(), sem == null ? null : sem.of(ad.id()));
    }

    // ---------- verifica dell'affinità semantica sui tuoi dati ----------

    /** Quanto un criterio separa gli annunci che hai salvato o a cui hai risposto da quelli che hai scartato. */
    public record Measure(String id, String label, Double auc) {}
    public record CheckResult(int positives, int negatives, int minPerClass, boolean enough, List<Measure> measures, List<String> notes) {}

    static final int MIN_PER_CLASS = 8;

    /**
     * Misura sui dati dell'utente se l'affinità semantica aiuta: positivi = annunci salvati o con candidatura, negativi = scartati
     * (non salvati né con candidatura), solo quelli con vettore calcolato. Misura l'AUC: 0,5 = come tirare a sorte, 1 = separazione perfetta.
     * Non lancia nessuna chiamata esterna.
     */
    public CheckResult check(String username) {
        long userId = ads.userId(username);
        Set<Long> positive = new LinkedHashSet<>();
        for (String state : List.of("saved", "applied")) {
            for (AdItem a : ads.candidates(username, stateQuery(state), maxAds).items()) positive.add(a.id());
        }
        Set<Long> negative = new LinkedHashSet<>();
        for (AdItem a : ads.candidates(username, stateQuery("dismissed"), maxAds).items()) {
            if (!positive.contains(a.id())) negative.add(a.id());
        }
        Set<Long> all = new LinkedHashSet<>(positive);
        all.addAll(negative);
        SemanticService.Context sem = semantic.context(username, all);
        positive.removeIf(id -> sem.vector(id) == null);
        negative.removeIf(id -> sem.vector(id) == null);
        List<String> notes = new ArrayList<>();
        boolean enough = positive.size() >= MIN_PER_CLASS && negative.size() >= MIN_PER_CLASS;
        if (sem.profile() == null) {
            notes.add("Il vettore del tuo profilo non è calcolato: usa «Calcola le affinità».");
            return new CheckResult(0, 0, MIN_PER_CLASS, false, List.of(), notes);
        }
        if (!enough) {
            notes.add("Servono almeno " + MIN_PER_CLASS + " annunci per gruppo (salvati o con candidatura; scartati) con affinità calcolata: "
                    + "con meno dati la misura non è affidabile.");
        }
        notes.add("Gli annunci scartati lo sono per ragioni diverse (sede, stipendio, settore): una parte non dipende dal significato del testo.");
        notes.add("Con pochi casi l'AUC oscilla molto: differenze di pochi centesimi non sono significative.");

        Map<Long, AdItem> items = new java.util.HashMap<>();
        for (Long id : all) {
            if (sem.vector(id) != null) items.put(id, ads.get(username, id));
        }
        Map<Long, String> texts = texts(new ArrayList<>(items.keySet()));
        Profile profile = profiles.get(userId);
        RankingPrefs base = prefs.get(userId);
        LocalDate today = LocalDate.now();
        RankingPrefs without = withSemanticWeight(base, 0);
        RankingPrefs with = withSemanticWeight(base, 3);

        double[][] cos = new double[2][];
        double[][] f6 = new double[2][];
        double[][] f7 = new double[2][];
        List<Set<Long>> groups = List.of(positive, negative);
        for (int g = 0; g < 2; g++) {
            Set<Long> ids = groups.get(g);
            cos[g] = new double[ids.size()];
            f6[g] = new double[ids.size()];
            f7[g] = new double[ids.size()];
            int i = 0;
            for (Long id : ids) {
                AdItem ad = items.get(id);
                AdScorer.Semantic s = sem.of(id);
                cos[g][i] = s.cosine() != null ? s.cosine() : Double.NaN;
                f6[g][i] = AdScorer.score(input(ad, texts.get(id), null), profile, without, today).raw();
                AdScorer.Input withSem = new AdScorer.Input(ad.title(), ad.location(), ad.remote(), ad.salaryText(), ad.contractText(),
                        ad.publishedAt(), texts.get(id) != null ? texts.get(id) : ad.excerpt(), s);
                f7[g][i] = AdScorer.score(withSem, profile, with, today).raw();
                i++;
            }
        }
        List<Measure> measures = new ArrayList<>();
        measures.add(new Measure("COSINE", "Solo affinità semantica (coseno)", Vectors.auc(clean(cos[0]), clean(cos[1]))));
        measures.add(new Measure("RANK", "Punteggio attuale senza affinità semantica", Vectors.auc(f6[0], f6[1])));
        measures.add(new Measure("RANK_SEMANTIC", "Punteggio con affinità semantica (peso 3)", Vectors.auc(f7[0], f7[1])));
        return new CheckResult(positive.size(), negative.size(), MIN_PER_CLASS, enough, measures, notes);
    }

    private static double[] clean(double[] v) {
        return java.util.Arrays.stream(v).filter(d -> !Double.isNaN(d)).toArray();
    }

    private static RankingPrefs withSemanticWeight(RankingPrefs p, int w) {
        Map<Criterion, Integer> m = new EnumMap<>(p.weights());
        m.put(Criterion.SEMANTIC, w);
        return new RankingPrefs(m, p.wantedContracts(), p.minSalaryYear());
    }

    private static AdSearchQuery stateQuery(String state) {
        return new AdSearchQuery(null, null, null, null, null, null, state, null, 0, 1);
    }

    private Map<Long, String> texts(List<Long> ids) {
        Map<Long, String> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        jdbc.query("""
                SELECT id, left(COALESCE(description_full, description_excerpt, ''), :max) AS t
                FROM job_ads WHERE id IN (:ids)
                """, new MapSqlParameterSource().addValue("ids", ids).addValue("max", TEXT_CHARS),
                rs -> {
                    out.put(rs.getLong("id"), rs.getString("t"));
                });
        return out;
    }

    // ---------- impostazioni ----------

    public SettingsView settings(String username) {
        long userId = ads.userId(username);
        return view(userId, prefs.get(userId));
    }

    public SettingsView saveSettings(String username, Map<String, Integer> weights, List<String> contracts, Integer minSalaryYear) {
        long userId = ads.userId(username);
        return view(userId, prefs.save(userId, weights, contracts, minSalaryYear));
    }

    private SettingsView view(long userId, RankingPrefs p) {
        Profile profile = profiles.get(userId);
        List<CriterionInfo> criteria = new ArrayList<>();
        for (Criterion c : Criterion.values()) {
            String note = c == Criterion.SEMANTIC
                    ? (semantic.isReady(userId) ? null : readiness(c, profile, p)) : readiness(c, profile, p);
            criteria.add(new CriterionInfo(c.name(), c.label(), c.description(), p.weight(c), note == null, note));
        }
        List<ContractOption> options = new ArrayList<>();
        for (ContractType t : ContractType.values()) options.add(new ContractOption(t.name(), ContractFamilies.label(t)));
        List<String> wanted = p.wantedContracts().stream().map(Enum::name).sorted().toList();
        ProfileHints hints = new ProfileHints(profile.skills().size(), profile.desiredRoles(), profile.desiredLocations(),
                profile.remotePreference() == null ? "ANY" : profile.remotePreference());
        return new SettingsView(criteria, options, wanted, p.minSalaryYear(), hints, maxAds);
    }

    /** Null se il criterio ha ciò che gli serve per funzionare; altrimenti che cosa manca. */
    private static String readiness(Criterion c, Profile profile, RankingPrefs p) {
        return switch (c) {
            case SKILLS -> profile.skills().isEmpty() ? "Indica le tue competenze nel profilo." : null;
            case ROLE -> profile.desiredRoles().isEmpty() ? "Indica i ruoli che cerchi nel profilo." : null;
            case LOCATION -> profile.desiredLocations().isEmpty() ? "Indica le zone nel profilo." : null;
            case REMOTE -> "ANY".equals(profile.remotePreference()) || profile.remotePreference() == null
                    ? "Nel profilo hai indicato «qualsiasi»: scegli sede, ibrido o remoto." : null;
            case CONTRACT -> p.wantedContracts().isEmpty() ? "Scegli almeno un tipo di contratto." : null;
            case SALARY -> p.minSalaryYear() == null ? "Indica uno stipendio minimo annuo." : null;
            case FRESHNESS -> null;
            case SEMANTIC -> "Attiva il consenso e calcola le affinità nella sezione «Affinità semantica» qui sotto.";
        };
    }
}
