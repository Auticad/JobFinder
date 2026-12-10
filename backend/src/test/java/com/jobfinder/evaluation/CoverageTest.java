package com.jobfinder.evaluation;

import com.jobfinder.evaluation.Coverage.RequirementResult;
import com.jobfinder.evaluation.RequirementParser.Requirement;
import com.jobfinder.evaluation.Suggestions.Suggestion;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class CoverageTest {

    private static final String CV = "Sviluppatore backend. Competenze: Java, Spring Boot, PostgreSQL. Reportistica con PowerBI.";
    private static final String PROFILE = "Conosco Docker e Kubernetes.";

    private static Requirement req(String label, String type, String... terms) {
        return new Requirement(label, type, List.of(terms), "frase dell'annuncio su " + label);
    }

    private final List<Requirement> reqs = List.of(
            req("Java", "MUST", "Java"),
            req("Power BI", "MUST", "Power BI", "PowerBI"),
            req("Docker", "MUST", "Docker"),
            req("Cloud AWS", "MUST", "AWS", "Amazon Web Services"),
            req("Kafka", "NICE", "Kafka"),
            req("Spring", "NICE", "Spring Boot"));

    @Test
    void ogniRequisitoHaLoStatoGiustoELaProva() {
        List<RequirementResult> r = Coverage.evaluate(reqs, CV, PROFILE);
        assertThat(r).extracting(RequirementResult::status).containsExactly(
                Coverage.COVERED, Coverage.COVERED, Coverage.IN_PROFILE, Coverage.MISSING, Coverage.MISSING, Coverage.COVERED);
        assertThat(r.get(1).matchedTerm()).isEqualTo("PowerBI");
        assertThat(r.get(1).cvSnippet()).contains("PowerBI");
        assertThat(r.get(2).profileSnippet()).contains("Docker");
        assertThat(r.get(2).cvSnippet()).isNull();
        assertThat(r.get(3).cvSnippet()).isNull();
    }

    @Test
    void ilRiepilogoContaSeparatamenteObbligatoriEGraditi() {
        Coverage.Summary s = Coverage.summarize(Coverage.evaluate(reqs, CV, PROFILE));
        assertThat(s.mustTotal()).isEqualTo(4);
        assertThat(s.mustCovered()).isEqualTo(2);
        assertThat(s.mustInProfile()).isEqualTo(1);
        assertThat(s.mustMissing()).isEqualTo(1);
        assertThat(s.niceTotal()).isEqualTo(2);
        assertThat(s.niceCovered()).isEqualTo(1);
        assertThat(s.niceMissing()).isEqualTo(1);
    }

    @Test
    void iConsigliSonoAncoratiEInOrdineDiPriorita() {
        List<RequirementResult> r = Coverage.evaluate(reqs, CV, PROFILE);
        CvReadability.Report report = new CvReadability.Report(List.of(
                new CvReadability.Check("email", "Indirizzo email", CvReadability.FAIL, "Nessuna email.", "Scrivila come testo."),
                new CvReadability.Check("phone", "Telefono", CvReadability.WARN, "Nessun telefono.", "Aggiungilo."),
                new CvReadability.Check("size", "Peso", CvReadability.OK, "1 MB", null)), 1, 1, 1);
        List<Suggestion> s = Suggestions.build(r, report);
        assertThat(s).extracting(Suggestion::kind).containsExactly(
                "READABILITY_FAIL", "MISSING_MUST", "IN_PROFILE", "READABILITY_WARN", "MISSING_NICE");

        Suggestion must = s.get(1);
        assertThat(must.title()).isEqualTo("Cloud AWS");
        assertThat(must.adQuote()).isEqualTo("frase dell'annuncio su Cloud AWS");
        assertThat(must.text()).contains("AWS").contains("non scriverlo");

        Suggestion inProfile = s.get(2);
        assertThat(inProfile.text()).contains("Docker").contains("anche nel CV");
        assertThat(inProfile.evidence()).contains("Docker");

        assertThat(s.get(0).evidence()).isEqualTo("Nessuna email.");
        assertThat(s.get(0).adQuote()).isNull();
    }

    @Test
    void senzaProblemiNonCisonoConsigli() {
        List<RequirementResult> r = Coverage.evaluate(List.of(req("Java", "MUST", "Java")), CV, "");
        CvReadability.Report ok = new CvReadability.Report(List.of(
                new CvReadability.Check("size", "Peso", CvReadability.OK, "1 MB", null)), 1, 0, 0);
        assertThat(Suggestions.build(r, ok)).isEmpty();
    }

    @Test
    void iConsigliSonoLimitati() {
        List<Requirement> many = new java.util.ArrayList<>();
        for (int i = 0; i < 15; i++) many.add(req("Tecnologia" + i, "MUST", "Tecnologia" + i));
        List<Suggestion> s = Suggestions.build(Coverage.evaluate(many, CV, ""),
                new CvReadability.Report(List.of(), 0, 0, 0));
        assertThat(s).hasSize(Suggestions.MAX);
    }

    @Test
    void nonCOEMaiUnPunteggioUnico() {
        // il riepilogo ha solo conteggi: nessun campo numerico "score" o percentuale
        assertThat(Coverage.Summary.class.getRecordComponents()).extracting(c -> c.getName())
                .noneMatch(n -> n.toLowerCase().contains("score") || n.toLowerCase().contains("percent"));
    }
}
