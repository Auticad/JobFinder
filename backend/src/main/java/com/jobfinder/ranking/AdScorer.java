package com.jobfinder.ranking;

import com.jobfinder.ads.AdDtos.AdScore;
import com.jobfinder.ads.AdDtos.ScoreComponent;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import com.jobfinder.candidate.SkillTerms;
import com.jobfinder.evaluation.TermMatcher;
import com.jobfinder.robot.ContractType;

import java.text.NumberFormat;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Punteggio ponderato e spiegabile di un annuncio, senza intelligenza artificiale.
 * <p>
 * Ogni criterio con peso maggiore di zero dà un valore tra 0 e 1, oppure "non valutabile" (dato mancante nell'annuncio
 * o nel profilo). Il punteggio è 100 × Σ(peso × valore) / Σ(pesi dei criteri valutabili): un criterio non valutabile
 * non conta né a favore né contro, e viene mostrato come tale. Il punto di ogni criterio è il suo contributo al
 * totale, quindi la somma dei punti è il punteggio.
 * <p>
 * Conseguenza da conoscere: con pochi criteri valutabili il punteggio poggia su pochi dati; per questo si riporta
 * sempre "su quanti criteri attivi" è calcolato. Il confronto è di forma (parole intere), non di significato.
 */
public final class AdScorer {

    public static final String METHOD = "rank-v1";
    /** Con tante competenze in comune si ha il valore pieno: così un profilo ampio non penalizza. */
    static final int SKILLS_FOR_FULL = 5;
    /** Dopo tanti giorni dalla pubblicazione il valore di freschezza è zero. */
    static final int FRESH_DAYS = 30;

    private static final Set<String> STOPWORDS = Set.of("di", "e", "ed", "a", "in", "per", "il", "lo", "la", "le", "un", "una",
            "the", "of", "and", "for", "to", "an");
    private static final List<String> HYBRID_WORDS = List.of("ibrido", "ibrida", "hybrid");

    /** I dati dell'annuncio che servono al punteggio. description è il testo (anche lungo) della descrizione. */
    public record Input(String title, String location, boolean remote, String salaryText, String contractText,
                        LocalDateTime publishedAt, String description, Semantic semantic) {
        public Input(String title, String location, boolean remote, String salaryText, String contractText,
                     LocalDateTime publishedAt, String description) {
            this(title, location, remote, salaryText, contractText, publishedAt, description, null);
        }
    }

    /**
     * Affinità semantica già calcolata per l'annuncio (Fase 7). {@code percentile} (0-1) dice quanti degli annunci di
     * riferimento sono meno vicini al profilo; {@code unknown} spiega perché non c'è (vettore mancante, consenso…).
     */
    public record Semantic(Double cosine, Double percentile, int reference, String unknown) {
        public static Semantic unknown(String why) {
            return new Semantic(null, null, 0, why);
        }
    }

    /** Il punteggio spiegato e il valore non arrotondato (serve a ordinare; -1 se non calcolabile). */
    public record Result(AdScore score, double raw) {}

    private record Eval(Double value, String evidence) {
        static Eval of(double value, String evidence) {
            return new Eval(Math.max(0, Math.min(1, value)), evidence);
        }

        static Eval unknown(String why) {
            return new Eval(null, why);
        }
    }

    private AdScorer() {}

    public static Result score(Input ad, Profile profile, RankingPrefs prefs, LocalDate today) {
        String body = ad.description() == null ? "" : ad.description();
        String title = ad.title() == null ? "" : ad.title();
        TermMatcher full = new TermMatcher(title + "\n" + body);

        List<ScoreComponent> parts = new ArrayList<>();
        double numerator = 0;
        int denominator = 0;
        int active = 0;
        int evaluated = 0;
        List<Object[]> raw = new ArrayList<>();   // [criterio, peso, Eval]
        for (Criterion c : Criterion.values()) {
            int w = prefs.weight(c);
            if (w <= 0) continue;
            active++;
            Eval e = switch (c) {
                case SKILLS -> skills(profile, body, full);
                case ROLE -> role(profile, title, body);
                case LOCATION -> location(profile, ad);
                case REMOTE -> remote(profile, ad, full);
                case CONTRACT -> contract(prefs, ad, full);
                case SALARY -> salary(prefs, ad);
                case FRESHNESS -> freshness(ad, today);
                case SEMANTIC -> semantic(ad.semantic());
            };
            raw.add(new Object[] {c, w, e});
            if (e.value() != null) {
                evaluated++;
                numerator += w * e.value();
                denominator += w;
            }
        }
        for (Object[] r : raw) {
            Criterion c = (Criterion) r[0];
            int w = (Integer) r[1];
            Eval e = (Eval) r[2];
            Double points = e.value() == null ? null : round1(100.0 * w * e.value() / denominator);
            parts.add(new ScoreComponent(c.name(), c.label(), w, e.value() == null ? null : round2(e.value()), points, e.evidence()));
        }
        if (denominator == 0) {
            return new Result(new AdScore(null, evaluated, active, parts, METHOD), -1);
        }
        double total = 100.0 * numerator / denominator;
        return new Result(new AdScore((int) Math.round(total), evaluated, active, parts, METHOD), total);
    }

    // ---------- criteri ----------

    private static Eval skills(Profile profile, String body, TermMatcher full) {
        List<String> skills = profile.skills();
        if (skills.isEmpty()) return Eval.unknown("Nel profilo non hai indicato competenze.");
        if (body.isBlank()) return Eval.unknown("L'annuncio non ha una descrizione: non si possono cercare le competenze.");
        List<String> found = new ArrayList<>();
        List<String> viaAlias = new ArrayList<>();
        for (String item : skills) {
            List<String> forms = SkillTerms.all(item);
            if (forms.isEmpty()) continue;
            for (int i = 0; i < forms.size(); i++) {
                if (full.find(forms.get(i)).isPresent()) {
                    String name = forms.get(0);
                    found.add(name);
                    if (i > 0) viaAlias.add(name + " (come «" + forms.get(i) + "»)");
                    break;
                }
            }
        }
        int target = Math.min(skills.size(), SKILLS_FOR_FULL);
        double value = Math.min(1.0, (double) found.size() / target);
        if (found.isEmpty()) {
            return Eval.of(0, "Nessuna delle tue " + skills.size() + " competenze compare nell'annuncio.");
        }
        String via = viaAlias.isEmpty() ? "" : " Trovate con un alias: " + shown(viaAlias, 4) + ".";
        return Eval.of(value, "Compaiono " + found.size() + " competenze: " + shown(found, 8)
                + " (con " + target + " si ha il valore pieno)." + via);
    }

    private static Eval semantic(Semantic s) {
        if (s == null) return Eval.unknown("L'affinità semantica non è disponibile.");
        if (s.unknown() != null || s.percentile() == null || s.cosine() == null) {
            return Eval.unknown(s.unknown() != null ? s.unknown() : "L'affinità semantica non è disponibile.");
        }
        long pct = Math.round(100 * s.percentile());
        return Eval.of(s.percentile(), "Il testo dell'annuncio è più vicino al tuo profilo di quello di circa " + pct + "% dei tuoi "
                + s.reference() + " annunci (somiglianza " + String.format(Locale.ITALIAN, "%.2f", s.cosine())
                + "). È un valore relativo ai tuoi annunci, non assoluto.");
    }

    private static Eval role(Profile profile, String title, String body) {
        if (profile.desiredRoles().isEmpty()) return Eval.unknown("Nel profilo non hai indicato i ruoli che cerchi.");
        Set<String> titleWords = new TermMatcher(title).words();
        Set<String> bodyWords = new TermMatcher(body).words();
        double best = -1;
        String evidence = null;
        for (String role : profile.desiredRoles()) {
            Set<String> words = TermMatcher.tokenize(role).stream().map(TermMatcher.Token::text)
                    .filter(w -> !STOPWORDS.contains(w)).collect(Collectors.toCollection(LinkedHashSet::new));
            if (words.isEmpty()) continue;
            long inTitle = words.stream().filter(titleWords::contains).count();
            long inBody = words.stream().filter(bodyWords::contains).count();
            double fromTitle = (double) inTitle / words.size();
            double fromBody = 0.5 * inBody / words.size();
            double value = Math.max(fromTitle, fromBody);
            if (value > best) {
                best = value;
                if (inTitle == 0 && inBody == 0) {
                    evidence = "Il titolo non contiene le parole dei ruoli che cerchi.";
                } else if (fromTitle >= fromBody) {
                    evidence = "Ruolo «" + role + "»: nel titolo " + inTitle + " parole su " + words.size() + ".";
                } else {
                    evidence = "Ruolo «" + role + "»: non nel titolo; nella descrizione " + inBody + " parole su "
                            + words.size() + " (valgono la metà).";
                }
            }
        }
        if (best < 0) return Eval.unknown("I ruoli del profilo non contengono parole utili al confronto.");
        return Eval.of(best, evidence);
    }

    private static Eval location(Profile profile, Input ad) {
        List<String> zones = profile.desiredLocations();
        if (zones.isEmpty()) return Eval.unknown("Nel profilo non hai indicato zone.");
        if (ad.remote()) return Eval.unknown("Annuncio da remoto: la zona non conta (vale il criterio sul remoto).");
        if (ad.location() == null || ad.location().isBlank()) return Eval.unknown("L'annuncio non indica la località.");
        TermMatcher m = new TermMatcher(ad.location());
        for (String z : zones) {
            if (m.find(z).isPresent()) return Eval.of(1, "Località «" + ad.location().strip() + "»: corrisponde a «" + z + "».");
        }
        return Eval.of(0, "Località «" + ad.location().strip() + "»: non è tra le tue zone (" + shown(zones, 5) + ").");
    }

    private static Eval remote(Profile profile, Input ad, TermMatcher full) {
        String pref = profile.remotePreference();
        if (pref == null || pref.isBlank() || pref.equals("ANY")) {
            return Eval.unknown("Nel profilo hai indicato «qualsiasi»: nessuna preferenza da confrontare.");
        }
        boolean hybrid = full.findAny(HYBRID_WORDS).isPresent();
        String what = ad.remote() ? "segnalato da remoto" : hybrid ? "descritto come ibrido" : "non segnalato come remoto";
        return switch (pref) {
            case "REMOTE" -> Eval.of(ad.remote() ? 1 : hybrid ? 0.5 : 0, "Preferisci il remoto; l'annuncio è " + what + ".");
            case "ONSITE" -> Eval.of(ad.remote() ? 0 : hybrid ? 0.5 : 1, "Preferisci lavorare in sede; l'annuncio è " + what + ".");
            case "HYBRID" -> {
                if (hybrid) yield Eval.of(1, "Preferisci l'ibrido; l'annuncio è descritto come ibrido.");
                if (ad.remote()) yield Eval.of(0.5, "Preferisci l'ibrido; l'annuncio è segnalato da remoto (compatibile solo in parte).");
                yield Eval.unknown("Preferisci l'ibrido, ma l'annuncio non dice se lo è.");
            }
            default -> Eval.unknown("Preferenza sul remoto non riconosciuta.");
        };
    }

    private static Eval contract(RankingPrefs prefs, Input ad, TermMatcher full) {
        Set<ContractType> wanted = prefs.wantedContracts();
        if (wanted.isEmpty()) return Eval.unknown("Non hai scelto tipi di contratto graditi.");
        String text = ad.contractText() == null ? "" : ad.contractText().strip();
        Set<ContractType> types = ContractFamilies.in(text);
        String source = "contratto indicato";
        if (types.isEmpty()) {
            Set<ContractType> fromText = new LinkedHashSet<>();
            ContractFamilies.WORDS.forEach((type, words) -> {
                if (full.findAny(words).isPresent()) fromText.add(type);
            });
            if (fromText.size() == 1) {
                types = fromText;
                source = "dal testo dell'annuncio";
            } else {
                return Eval.unknown(text.isEmpty()
                        ? "L'annuncio non indica chiaramente il contratto."
                        : "Il contratto indicato («" + text + "») non dice di che tipo è.");
            }
        }
        String names = types.stream().map(ContractFamilies::label).collect(Collectors.joining(", "));
        boolean ok = types.stream().anyMatch(wanted::contains);
        String prefers = wanted.stream().map(ContractFamilies::label).sorted().collect(Collectors.joining(", "));
        return ok
                ? Eval.of(1, "Contratto: " + names + " (" + source + "), tra i tuoi preferiti.")
                : Eval.of(0, "Contratto: " + names + " (" + source + "), non è tra i tuoi preferiti (" + prefers + ").");
    }

    private static Eval salary(RankingPrefs prefs, Input ad) {
        Integer min = prefs.minSalaryYear();
        if (min == null) return Eval.unknown("Non hai indicato uno stipendio minimo annuo.");
        if (ad.salaryText() == null || ad.salaryText().isBlank()) return Eval.unknown("L'annuncio non indica la retribuzione.");
        var annual = SalaryParser.parse(ad.salaryText());
        if (annual.isEmpty()) {
            return Eval.unknown("La retribuzione indicata («" + ad.salaryText().strip()
                    + "») non è leggibile con certezza: periodo o valuta non chiari.");
        }
        SalaryParser.Annual a = annual.get();
        double value = a.max() >= min ? 1 : a.max() / min;
        String range = a.min() == a.max() ? euro(a.max()) : euro(a.min()) + " – " + euro(a.max());
        return Eval.of(value, "Indicato «" + ad.salaryText().strip() + "» (" + a.how() + "): " + range + " l'anno; il tuo minimo è "
                + euro(min) + ". Lordo o netto non è noto.");
    }

    private static Eval freshness(Input ad, LocalDate today) {
        if (ad.publishedAt() == null) return Eval.unknown("L'annuncio non indica la data di pubblicazione.");
        long days = Math.max(0, ChronoUnit.DAYS.between(ad.publishedAt().toLocalDate(), today));
        String when = days == 0 ? "oggi" : days == 1 ? "ieri" : days + " giorni fa";
        return Eval.of(1.0 - (double) days / FRESH_DAYS, "Pubblicato " + when + ".");
    }

    // ---------- formati ----------

    private static String shown(List<String> items, int max) {
        String s = items.stream().limit(max).collect(Collectors.joining(", "));
        return items.size() > max ? s + " e altre " + (items.size() - max) : s;
    }

    private static String euro(double v) {
        return NumberFormat.getIntegerInstance(Locale.ITALY).format(Math.round(v)) + " €";
    }

    private static double round1(double v) {
        return Math.round(v * 10) / 10.0;
    }

    private static double round2(double v) {
        return Math.round(v * 100) / 100.0;
    }
}
