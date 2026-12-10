package com.jobfinder.evaluation;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class TermMatcherTest {

    @Test
    void troveParoleIntereSenzaMaiuscoleNeAccenti() {
        TermMatcher m = new TermMatcher("Sviluppatore JAVA con esperienza di analisi dati e perché no, ottima università.");
        assertThat(m.find("java")).isPresent();
        assertThat(m.find("universita")).isPresent();
        assertThat(m.find("perche")).isPresent();
    }

    @Test
    void nonTrovaPartiDiUnaParola() {
        TermMatcher m = new TermMatcher("Esperienza con JavaScript e TypeScript");
        assertThat(m.find("Java")).isEmpty();
        assertThat(m.find("Script")).isEmpty();
        assertThat(m.find("JavaScript")).isPresent();
    }

    @Test
    void sigleConSimboliEPuntiSiLeggonoPerIntero() {
        TermMatcher m = new TermMatcher("Competenze: C++, C#, Node.js, .NET e CI/CD. Ho usato Java.");
        assertThat(m.find("C++")).isPresent();
        assertThat(m.find("C#")).isPresent();
        assertThat(m.find("Node.js")).isPresent();
        assertThat(m.find(".NET")).isPresent();
        assertThat(m.find("CI/CD")).isPresent();
        assertThat(m.find("Java")).as("il punto finale della frase non fa parte della parola").isPresent();
        assertThat(m.find("C")).as("la C di C++ non è la lettera C").isEmpty();
    }

    @Test
    void ilTermineDiPiuParoleDeveEssereConsecutivo() {
        TermMatcher m = new TermMatcher("Uso Power BI e SQL Server ogni giorno; Power e anche BI separati");
        assertThat(m.find("Power BI")).isPresent();
        assertThat(m.find("SQL Server")).isPresent();
        assertThat(new TermMatcher("Power e poi BI").find("Power BI")).isEmpty();
    }

    @Test
    void ilBranoDiProvaContieneIlTermineEIlContestoESenzaAccapo() {
        TermMatcher m = new TermMatcher("Esperienza\nSviluppo backend in Java\ncon Spring Boot e PostgreSQL per tre anni.");
        TermMatcher.Hit hit = m.find("Spring Boot").orElseThrow();
        assertThat(hit.snippet()).contains("Spring Boot").doesNotContain("\n");
        assertThat(hit.term()).isEqualTo("Spring Boot");
    }

    @Test
    void findAnyRestituisceLaPrimaVarianteTrovata() {
        TermMatcher m = new TermMatcher("Reportistica con PowerBI");
        assertThat(m.findAny(List.of("Power BI", "PowerBI")).orElseThrow().term()).isEqualTo("PowerBI");
        assertThat(m.findAny(List.of("Tableau", "Qlik"))).isEmpty();
    }

    @Test
    void testoVuotoONulloNonDanneggiaNulla() {
        assertThat(new TermMatcher(null).find("Java")).isEmpty();
        assertThat(new TermMatcher("   ").find("Java")).isEmpty();
        assertThat(new TermMatcher("Java").find("   ")).isEmpty();
        assertThat(new TermMatcher("Java").find(null)).isEmpty();
    }

    @Test
    void laCitazioneDeveStareNelTestoEAvereAlmenoDueParole() {
        TermMatcher ad = new TermMatcher("Requisiti: laurea in informatica e conoscenza di SQL.");
        assertThat(ad.containsPhrase("conoscenza di SQL")).isTrue();
        assertThat(ad.containsPhrase("Laurea in  Informatica")).isTrue();
        assertThat(ad.containsPhrase("conoscenza di Python")).isFalse();
        assertThat(ad.containsPhrase("SQL")).as("una parola sola non basta come citazione").isFalse();
        assertThat(ad.containsPhrase(null)).isFalse();
    }
}
