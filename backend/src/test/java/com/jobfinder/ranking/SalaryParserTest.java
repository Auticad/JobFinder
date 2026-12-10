package com.jobfinder.ranking;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class SalaryParserTest {

    private static SalaryParser.Annual p(String text) {
        return SalaryParser.parse(text).orElseThrow(() -> new AssertionError("Non letto: " + text));
    }

    @Test
    void intervalloConPuntiDelleMigliaia() {
        SalaryParser.Annual a = p("30.000 - 40.000");
        assertThat(a.min()).isEqualTo(30_000);
        assertThat(a.max()).isEqualTo(40_000);
    }

    @Test
    void valutaEPeriodoEspliciti() {
        SalaryParser.Annual a = p("EUR 28000 all'anno");
        assertThat(a.min()).isEqualTo(28_000);
        assertThat(a.how()).contains("annuo");
        assertThat(p("RAL 32k").max()).isEqualTo(32_000);
        assertThat(p("€ 35.000 - 45.000 annui").min()).isEqualTo(35_000);
    }

    @Test
    void importoMensileSiMoltiplicaPerDodici() {
        SalaryParser.Annual a = p("€ 2.000 al mese");
        assertThat(a.max()).isEqualTo(24_000);
        assertThat(a.how()).contains("mensile");
        assertThat(p("1500 euro mensili").max()).isEqualTo(18_000);
    }

    @Test
    void unSoloImportoValeComeMinimoEMassimo() {
        SalaryParser.Annual a = p("45.000 €");
        assertThat(a.min()).isEqualTo(45_000);
        assertThat(a.max()).isEqualTo(45_000);
    }

    @Test
    void estremiInvertitiSiRiordinano() {
        SalaryParser.Annual a = p("40.000 - 30.000");
        assertThat(a.min()).isEqualTo(30_000);
        assertThat(a.max()).isEqualTo(40_000);
    }

    @Test
    void nelDubbioNonIndovina() {
        assertThat(SalaryParser.parse(null)).isEmpty();
        assertThat(SalaryParser.parse("  ")).isEmpty();
        assertThat(SalaryParser.parse("Da concordare")).isEmpty();
        assertThat(SalaryParser.parse("€ 12 all'ora")).isEmpty();           // orario: non si converte
        assertThat(SalaryParser.parse("100 € al giorno")).isEmpty();
        assertThat(SalaryParser.parse("$80k - 100k")).isEmpty();            // non è in euro
        assertThat(SalaryParser.parse("2.500")).isEmpty();                  // senza periodo e sotto 10.000: potrebbe essere mensile
        assertThat(SalaryParser.parse("30.000 + bonus 5.000 + auto 3.000")).isEmpty();  // più di due importi
        assertThat(SalaryParser.parse("5.000.000 €")).isEmpty();            // implausibile
    }
}
