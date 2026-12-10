package com.jobfinder.ranking;

import com.jobfinder.ads.AdDtos.AdScore;
import com.jobfinder.ads.AdDtos.ScoreComponent;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import com.jobfinder.robot.ContractType;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class AdScorerTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 10);

    private static Profile profile(List<String> skills, List<String> roles, List<String> zones, String remote) {
        return new Profile("", "", "", skills, List.of(), null, roles, zones, remote, null);
    }

    private static RankingPrefs only(Criterion c, int w) {
        return withWeights(Map.of(c, w), Set.of(), null);
    }

    /** Pesi: quelli indicati, tutti gli altri a zero. */
    private static RankingPrefs withWeights(Map<Criterion, Integer> given, Set<ContractType> contracts, Integer minSalary) {
        Map<Criterion, Integer> w = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) w.put(c, given.getOrDefault(c, 0));
        return new RankingPrefs(w, contracts, minSalary);
    }

    private static AdScorer.Input ad(String title, String location, boolean remote, String salary, String contract,
                                     LocalDateTime published, String description) {
        return new AdScorer.Input(title, location, remote, salary, contract, published, description);
    }

    private static AdScorer.Input simple(String title, String description) {
        return ad(title, "Milano", false, null, null, null, description);
    }

    private static ScoreComponent comp(AdScore s, Criterion c) {
        return s.components().stream().filter(x -> x.criterion().equals(c.name())).findFirst().orElseThrow();
    }

    private static final Profile EMPTY = profile(List.of(), List.of(), List.of(), "ANY");

    // ---------- competenze ----------

    @Test
    void competenzeLaMetaDelleCinqueDannoMezzoPunteggioPieno() {
        Profile p = profile(List.of("Java", "SQL", "Docker", "Kubernetes", "React", "Python"), List.of(), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Dev", "Cerchiamo Java, SQL e Docker."), p, only(Criterion.SKILLS, 5), TODAY).score();
        assertThat(comp(s, Criterion.SKILLS).value()).isEqualTo(0.6);          // 3 su 5
        assertThat(s.score()).isEqualTo(60);
        assertThat(comp(s, Criterion.SKILLS).evidence()).contains("Java", "SQL", "Docker");
    }

    @Test
    void competenzeUnProfiloPiccoloNonEPenalizzato() {
        Profile p = profile(List.of("Java", "SQL"), List.of(), List.of(), "ANY");   // bastano 2, non 5
        AdScore s = AdScorer.score(simple("Dev", "Java e SQL"), p, only(Criterion.SKILLS, 3), TODAY).score();
        assertThat(s.score()).isEqualTo(100);
    }

    @Test
    void competenzeAParoleIntereENonNelleParoleLunghe() {
        Profile p = profile(List.of("Java"), List.of(), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Dev", "Esperienza con JavaScript e TypeScript"), p, only(Criterion.SKILLS, 1), TODAY).score();
        assertThat(comp(s, Criterion.SKILLS).value()).isEqualTo(0.0);
        assertThat(comp(s, Criterion.SKILLS).evidence()).contains("Nessuna");
    }

    @Test
    void competenzeUnAliasTrovatoContaEIlNomeResta() {
        Profile p = profile(List.of("Power BI | PowerBI | Microsoft Power BI", "SQL"), List.of(), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Dev", "Richiesta esperienza con PowerBI e SQL."), p, only(Criterion.SKILLS, 3), TODAY).score();
        assertThat(comp(s, Criterion.SKILLS).value()).isEqualTo(1.0);          // 2 su 2: bastano 2
        String ev = comp(s, Criterion.SKILLS).evidence();
        assertThat(ev).contains("Power BI", "SQL").contains("alias").contains("come «PowerBI»");
    }

    @Test
    void competenzeSenzaAliasLaStessaCompetenzaNonSiPotevaTrovare() {
        Profile senza = profile(List.of("Power BI"), List.of(), List.of(), "ANY");
        Profile con = profile(List.of("Power BI | PowerBI"), List.of(), List.of(), "ANY");
        AdScorer.Input ad = simple("Dev", "Esperienza con PowerBI");
        assertThat(comp(AdScorer.score(ad, senza, only(Criterion.SKILLS, 3), TODAY).score(), Criterion.SKILLS).value()).isEqualTo(0.0);
        assertThat(comp(AdScorer.score(ad, con, only(Criterion.SKILLS, 3), TODAY).score(), Criterion.SKILLS).value()).isEqualTo(1.0);
    }

    @Test
    void competenzeNomeEAliasNellAnnuncioContanoUnaVoltaSola() {
        Profile p = profile(List.of("Java | JDK", "SQL"), List.of(), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Dev", "Java, JDK e basi di dati"), p, only(Criterion.SKILLS, 3), TODAY).score();
        assertThat(comp(s, Criterion.SKILLS).value()).isEqualTo(0.5);          // solo Java su 2
        assertThat(comp(s, Criterion.SKILLS).evidence()).doesNotContain("alias");   // è stato trovato con il nome
    }

    @Test
    void competenzeGliAliasSiCercanoComeParoleIntere() {
        Profile p = profile(List.of("Java | JDK"), List.of(), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Dev", "Stack JDKs e altro"), p, only(Criterion.SKILLS, 3), TODAY).score();
        assertThat(comp(s, Criterion.SKILLS).value()).isEqualTo(0.0);
    }

    @Test
    void competenzeNonValutabiliSenzaProfiloOSenzaDescrizione() {
        AdScore a = AdScorer.score(simple("Dev", "Java"), EMPTY, only(Criterion.SKILLS, 3), TODAY).score();
        assertThat(comp(a, Criterion.SKILLS).value()).isNull();
        assertThat(a.score()).isNull();
        Profile p = profile(List.of("Java"), List.of(), List.of(), "ANY");
        AdScore b = AdScorer.score(simple("Java dev", "  "), p, only(Criterion.SKILLS, 3), TODAY).score();
        assertThat(comp(b, Criterion.SKILLS).value()).isNull();
        assertThat(comp(b, Criterion.SKILLS).evidence()).contains("descrizione");
    }

    // ---------- ruolo ----------

    @Test
    void ruoloNelTitoloPesaPiuDellaDescrizione() {
        Profile p = profile(List.of(), List.of("Data Analyst"), List.of(), "ANY");
        RankingPrefs w = only(Criterion.ROLE, 4);
        assertThat(AdScorer.score(simple("Junior Data Analyst", ""), p, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(simple("Analyst, Business Data", ""), p, w, TODAY).score().score()).isEqualTo(100);  // ordine libero
        assertThat(AdScorer.score(simple("Data Engineer", ""), p, w, TODAY).score().score()).isEqualTo(50);           // una parola su due
        AdScore inDescrizione = AdScorer.score(simple("Impiegato", "Come data analyst nel team"), p, w, TODAY).score();
        assertThat(inDescrizione.score()).isEqualTo(50);                                                               // metà del valore
        assertThat(comp(inDescrizione, Criterion.ROLE).evidence()).contains("valgono la metà");
        assertThat(AdScorer.score(simple("Cuoco", "Cucina"), p, w, TODAY).score().score()).isEqualTo(0);
    }

    @Test
    void ruoloSiIgnoranoLeParoleVuote() {
        Profile p = profile(List.of(), List.of("Responsabile di magazzino"), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Responsabile magazzino", ""), p, only(Criterion.ROLE, 2), TODAY).score();
        assertThat(s.score()).isEqualTo(100);   // "di" non conta
    }

    @Test
    void ruoloVincePiuAdattoTraQuelliIndicati() {
        Profile p = profile(List.of(), List.of("Sviluppatore Java", "Data Analyst"), List.of(), "ANY");
        AdScore s = AdScorer.score(simple("Data Analyst", ""), p, only(Criterion.ROLE, 2), TODAY).score();
        assertThat(s.score()).isEqualTo(100);
        assertThat(comp(s, Criterion.ROLE).evidence()).contains("Data Analyst");
    }

    // ---------- zona e remoto ----------

    @Test
    void zonaCorrispondeAParoleIntere() {
        Profile p = profile(List.of(), List.of(), List.of("Monza", "Milano"), "ANY");
        RankingPrefs w = only(Criterion.LOCATION, 3);
        assertThat(AdScorer.score(ad("x", "Monza, MB", false, null, null, null, ""), p, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(ad("x", "Roma (RM)", false, null, null, null, ""), p, w, TODAY).score().score()).isEqualTo(0);
        AdScore remoto = AdScorer.score(ad("x", "Roma", true, null, null, null, ""), p, w, TODAY).score();
        assertThat(comp(remoto, Criterion.LOCATION).value()).isNull();                 // da remoto: la zona non conta
        assertThat(AdScorer.score(ad("x", " ", false, null, null, null, ""), p, w, TODAY).score().score()).isNull();
    }

    @Test
    void remotoSecondoLaPreferenza() {
        RankingPrefs w = only(Criterion.REMOTE, 3);
        AdScorer.Input remote = ad("x", "Roma", true, null, null, null, "");
        AdScorer.Input onsite = ad("x", "Roma", false, null, null, null, "");
        AdScorer.Input hybrid = ad("x", "Roma", false, null, null, null, "Modalità ibrida, 2 giorni in sede");

        Profile vuoleRemoto = profile(List.of(), List.of(), List.of(), "REMOTE");
        assertThat(AdScorer.score(remote, vuoleRemoto, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(hybrid, vuoleRemoto, w, TODAY).score().score()).isEqualTo(50);
        assertThat(AdScorer.score(onsite, vuoleRemoto, w, TODAY).score().score()).isEqualTo(0);

        Profile vuoleSede = profile(List.of(), List.of(), List.of(), "ONSITE");
        assertThat(AdScorer.score(onsite, vuoleSede, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(remote, vuoleSede, w, TODAY).score().score()).isEqualTo(0);

        Profile vuoleIbrido = profile(List.of(), List.of(), List.of(), "HYBRID");
        assertThat(AdScorer.score(hybrid, vuoleIbrido, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(remote, vuoleIbrido, w, TODAY).score().score()).isEqualTo(50);
        assertThat(AdScorer.score(onsite, vuoleIbrido, w, TODAY).score().score()).isNull();   // non lo dice: non si indovina

        assertThat(AdScorer.score(remote, profile(List.of(), List.of(), List.of(), "ANY"), w, TODAY).score().score()).isNull();
    }

    // ---------- contratto ----------

    @Test
    void contrattoDalCampoOppureDalTestoSeNonAmbiguo() {
        RankingPrefs w = withWeights(Map.of(Criterion.CONTRACT, 2), Set.of(ContractType.PERMANENT), null);
        assertThat(AdScorer.score(ad("x", "M", false, null, "Tempo indeterminato", null, ""), EMPTY, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(ad("x", "M", false, null, "Contratto a tempo determinato", null, ""), EMPTY, w, TODAY).score().score()).isEqualTo(0);
        // "indeterminato" non è "determinato": parole intere
        AdScore det = AdScorer.score(ad("x", "M", false, null, "Tempo determinato", null, ""), EMPTY, w, TODAY).score();
        assertThat(comp(det, Criterion.CONTRACT).evidence()).contains("tempo determinato").doesNotContain("tempo indeterminato,");
        // campo vuoto: si legge il testo solo se nomina un unico tipo
        assertThat(AdScorer.score(ad("x", "M", false, null, null, null, "Offriamo contratto a tempo indeterminato."), EMPTY, w, TODAY).score().score()).isEqualTo(100);
        AdScore ambiguo = AdScorer.score(ad("x", "M", false, null, null, null, "Stage di 6 mesi, poi tempo indeterminato"), EMPTY, w, TODAY).score();
        assertThat(ambiguo.score()).isNull();
        // "Full time" non dice il tipo
        AdScore ft = AdScorer.score(ad("x", "M", false, null, "Full time", null, "Testo"), EMPTY, w, TODAY).score();
        assertThat(ft.score()).isNull();
        assertThat(comp(ft, Criterion.CONTRACT).evidence()).contains("Full time");
    }

    @Test
    void contrattoNonValutabileSenzaPreferenze() {
        AdScore s = AdScorer.score(ad("x", "M", false, null, "Tempo indeterminato", null, ""), EMPTY, only(Criterion.CONTRACT, 2), TODAY).score();
        assertThat(s.score()).isNull();
    }

    // ---------- stipendio e freschezza ----------

    @Test
    void stipendioRispettoAlMinimo() {
        RankingPrefs w = withWeights(Map.of(Criterion.SALARY, 2), Set.of(), 30_000);
        assertThat(AdScorer.score(ad("x", "M", false, "30.000 - 40.000", null, null, ""), EMPTY, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(ad("x", "M", false, "€ 2.000 al mese", null, null, ""), EMPTY, w, TODAY).score().score()).isEqualTo(80);   // 24.000 su 30.000
        AdScore nd = AdScorer.score(ad("x", "M", false, "Da concordare", null, null, ""), EMPTY, w, TODAY).score();
        assertThat(nd.score()).isNull();
        assertThat(comp(nd, Criterion.SALARY).evidence()).contains("Da concordare");
        assertThat(AdScorer.score(ad("x", "M", false, null, null, null, ""), EMPTY, w, TODAY).score().score()).isNull();
        assertThat(AdScorer.score(ad("x", "M", false, "30.000", null, null, ""), EMPTY, only(Criterion.SALARY, 2), TODAY).score().score()).isNull();   // nessun minimo indicato
    }

    @Test
    void freschezzaScendeAZeroDopoTrentaGiorni() {
        RankingPrefs w = only(Criterion.FRESHNESS, 1);
        LocalDateTime now = TODAY.atTime(9, 0);
        assertThat(AdScorer.score(ad("x", "M", false, null, null, now, ""), EMPTY, w, TODAY).score().score()).isEqualTo(100);
        assertThat(AdScorer.score(ad("x", "M", false, null, null, now.minusDays(15), ""), EMPTY, w, TODAY).score().score()).isEqualTo(50);
        assertThat(AdScorer.score(ad("x", "M", false, null, null, now.minusDays(30), ""), EMPTY, w, TODAY).score().score()).isEqualTo(0);
        assertThat(AdScorer.score(ad("x", "M", false, null, null, now.minusDays(90), ""), EMPTY, w, TODAY).score().score()).isEqualTo(0);
        assertThat(AdScorer.score(ad("x", "M", false, null, null, now.plusDays(2), ""), EMPTY, w, TODAY).score().score()).isEqualTo(100);   // data nel futuro
        assertThat(AdScorer.score(ad("x", "M", false, null, null, null, ""), EMPTY, w, TODAY).score().score()).isNull();
    }

    // ---------- combinazione ----------

    @Test
    void ilPunteggioEMediaPonderataSoloSuiCriteriValutabili() {
        // competenze (peso 4) = 1.0; ruolo (peso 2) = 0.0; zona (peso 6) non valutabile: non conta
        Profile p = profile(List.of("Java"), List.of("Cuoco"), List.of(), "ANY");
        RankingPrefs w = withWeights(Map.of(Criterion.SKILLS, 4, Criterion.ROLE, 2, Criterion.LOCATION, 5), Set.of(), null);
        AdScorer.Result r = AdScorer.score(simple("Sviluppatore", "Java"), p, w, TODAY);
        AdScore s = r.score();
        assertThat(s.score()).isEqualTo(67);                       // 100 * (4*1 + 2*0) / 6
        assertThat(s.evaluated()).isEqualTo(2);
        assertThat(s.active()).isEqualTo(3);
        assertThat(comp(s, Criterion.LOCATION).value()).isNull();
        assertThat(comp(s, Criterion.LOCATION).points()).isNull();
        assertThat(comp(s, Criterion.SKILLS).points()).isCloseTo(66.7, within(0.05));
        assertThat(comp(s, Criterion.ROLE).points()).isEqualTo(0.0);
    }

    @Test
    void laSommaDeiPuntiEIlPunteggio() {
        Profile p = profile(List.of("Java", "SQL", "Docker", "Git", "Linux", "Spring"), List.of("Backend Developer"),
                List.of("Milano"), "REMOTE");
        RankingPrefs w = withWeights(Map.of(Criterion.SKILLS, 5, Criterion.ROLE, 4, Criterion.LOCATION, 3, Criterion.REMOTE, 3,
                Criterion.CONTRACT, 2, Criterion.SALARY, 2, Criterion.FRESHNESS, 1), Set.of(ContractType.PERMANENT), 35_000);
        AdScorer.Input in = ad("Backend Developer Java", "Milano", false, "30.000 - 38.000", "Tempo indeterminato",
                TODAY.minusDays(6).atTime(10, 0), "Stack: Java, SQL, Docker. Sede a Milano.");
        AdScorer.Result r = AdScorer.score(in, p, w, TODAY);
        double sum = r.score().components().stream().filter(c -> c.points() != null).mapToDouble(ScoreComponent::points).sum();
        assertThat(sum).isCloseTo(r.raw(), within(0.35));          // arrotondamenti a un decimale per criterio
        assertThat(r.score().score()).isEqualTo((int) Math.round(r.raw()));
        assertThat(r.score().evaluated()).isEqualTo(7);
        assertThat(r.score().method()).isEqualTo("rank-v1");
        r.score().components().forEach(c -> assertThat(c.evidence()).isNotBlank());
    }

    @Test
    void criteriConPesoZeroNonCompaiono() {
        AdScore s = AdScorer.score(simple("Dev", "Java"), profile(List.of("Java"), List.of(), List.of(), "ANY"),
                only(Criterion.SKILLS, 1), TODAY).score();
        assertThat(s.components()).hasSize(1);
        assertThat(s.active()).isEqualTo(1);
    }

    @Test
    void ilPesoCambiaLOrdine() {
        Profile p = profile(List.of("Java"), List.of("Cuoco"), List.of(), "ANY");
        AdScorer.Input a = simple("Sviluppatore", "Java");     // competenze 1, ruolo 0
        AdScorer.Input b = simple("Cuoco", "Cucina");           // competenze 0, ruolo 1
        RankingPrefs puntaSulleCompetenze = withWeights(Map.of(Criterion.SKILLS, 5, Criterion.ROLE, 1), Set.of(), null);
        RankingPrefs puntaSulRuolo = withWeights(Map.of(Criterion.SKILLS, 1, Criterion.ROLE, 5), Set.of(), null);
        assertThat(AdScorer.score(a, p, puntaSulleCompetenze, TODAY).raw()).isGreaterThan(AdScorer.score(b, p, puntaSulleCompetenze, TODAY).raw());
        assertThat(AdScorer.score(a, p, puntaSulRuolo, TODAY).raw()).isLessThan(AdScorer.score(b, p, puntaSulRuolo, TODAY).raw());
    }

    @Test
    void senzaNullaDaValutareIlPunteggioNonEsiste() {
        AdScorer.Result r = AdScorer.score(simple("Dev", "Java"), EMPTY, RankingPrefs.defaults(), TODAY);
        // con i pesi predefiniti e un profilo vuoto resta valutabile solo la freschezza, ma senza data non lo è
        assertThat(r.score().score()).isNull();
        assertThat(r.raw()).isEqualTo(-1);
        assertThat(r.score().evaluated()).isZero();
        assertThat(r.score().active()).isEqualTo(7);
    }

    // ---------- affinità semantica ----------

    private static AdScorer.Input withSemantic(AdScorer.Semantic sem) {
        return new AdScorer.Input("Dev", "Milano", false, null, null, null, "Java", sem);
    }

    @Test
    void laSemanticaNonEAttivaDiDefaultENonCompare() {
        assertThat(RankingPrefs.defaults().weight(Criterion.SEMANTIC)).isZero();
        AdScore s = AdScorer.score(withSemantic(new AdScorer.Semantic(0.5, 0.8, 50, null)),
                profile(List.of("Java"), List.of(), List.of(), "ANY"), RankingPrefs.defaults(), TODAY).score();
        assertThat(s.components()).noneMatch(c -> c.criterion().equals("SEMANTIC"));
    }

    @Test
    void laSemanticaUsaIlPercentileEDichiaraCheEUnValoreRelativo() {
        AdScore s = AdScorer.score(withSemantic(new AdScorer.Semantic(0.52, 0.78, 40, null)),
                EMPTY, only(Criterion.SEMANTIC, 3), TODAY).score();
        ScoreComponent c = comp(s, Criterion.SEMANTIC);
        assertThat(c.value()).isEqualTo(0.78);
        assertThat(s.score()).isEqualTo(78);
        assertThat(c.evidence()).contains("78%").contains("40").contains("0,52").contains("relativo");
    }

    @Test
    void laSemanticaMancanteEsceDalCalcoloConIlMotivo() {
        Profile p = profile(List.of("Java"), List.of(), List.of(), "ANY");
        RankingPrefs w = withWeights(Map.of(Criterion.SKILLS, 5, Criterion.SEMANTIC, 5), Set.of(), null);
        AdScore s = AdScorer.score(withSemantic(AdScorer.Semantic.unknown("Per questo annuncio non è ancora calcolata.")), p, w, TODAY).score();
        ScoreComponent c = comp(s, Criterion.SEMANTIC);
        assertThat(c.value()).isNull();
        assertThat(c.evidence()).contains("non è ancora calcolata");
        assertThat(s.score()).isEqualTo(100);              // conta solo la competenza: la semantica non penalizza
        assertThat(s.evaluated()).isEqualTo(1);
        assertThat(s.active()).isEqualTo(2);
        // senza nessun dato semantico (null) il comportamento è lo stesso
        AdScore none = AdScorer.score(simple("Dev", "Java"), p, w, TODAY).score();
        assertThat(comp(none, Criterion.SEMANTIC).value()).isNull();
    }
}
