package com.jobfinder.letters;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Pulizia della risposta e testi dei prompt della lettera. */
class LetterTextTest {

    @Test
    void ilSegnapostoDiventaIlNomeEIRecintiDiCodiceSiTolgono() {
        String out = LetterService.finish("```text\nGentile team,\n\nCordiali saluti\n[NOME]\n```", "Mario Rossi");
        assertThat(out).isEqualTo("Gentile team,\n\nCordiali saluti\nMario Rossi");
    }

    @Test
    void senzaNomeRestaUnSegnapostoLeggibile() {
        assertThat(LetterService.finish("Saluti\n[NOME]", "[Nome e cognome]")).endsWith("[Nome e cognome]");
    }

    @Test
    void ilTestoLungoVieneTroncatoEQuelloInvisibileRimosso() {
        String out = LetterService.finish("a\u200bb" + "x".repeat(20000), "N");
        assertThat(out).hasSize(LetterService.MAX_CONTENT_CHARS);
        assertThat(out).startsWith("abx");
    }

    @Test
    void unaRispostaVuotaRestaVuota() {
        assertThat(LetterService.finish("   ", "N")).isEmpty();
        assertThat(LetterService.finish(null, "N")).isEmpty();
    }

    @Test
    void leIstruzioniChiedonoDiNonInventareEUsanoIlSegnaposto() {
        String ins = LetterPrompts.instructions("it", "FORMAL");
        assertThat(ins).contains("italiano", "formale e sobrio", "Non inventare", LetterPrompts.NAME_PLACEHOLDER);
        assertThat(LetterPrompts.instructions("en", "WARM")).contains("inglese", "cordiale");
    }

    @Test
    void ilCompitoCitaAziendaIndicazioniEVariante() {
        assertThat(LetterPrompts.task("Acme", "", 1)).isEqualTo("Scrivi la lettera di presentazione per l'annuncio di Acme.");
        String t = LetterPrompts.task(null, "Metti in evidenza SQL", 3);
        assertThat(t).contains("Metti in evidenza SQL").contains("versione numero 3");
    }

    @Test
    void ilProfiloVuotoNonProduceTesto() {
        Profile empty = new Profile("", "", "", List.of(), List.of(), null, List.of(), List.of(), "ANY", null);
        assertThat(LetterPrompts.profileText(empty)).isBlank();
        Profile p = new Profile("Dev", "", "", List.of("Java", "SQL"), List.of(), 5, List.of("x"), List.of("y"), "ANY", null);
        assertThat(LetterPrompts.profileText(p)).contains("Titolo professionale: Dev", "Competenze: Java, SQL", "Anni di esperienza: 5")
                .doesNotContain("x").doesNotContain("Località");   // le preferenze non partono verso l'IA
    }

    @Test
    void agliAliasDelleCompetenzeNonSiInviaNullaAlServizioDiIa() {
        Profile p = new Profile("", "", "", List.of("Power BI | PowerBI | Microsoft Power BI", "SQL"), List.of(), null, List.of(), List.of(), "ANY", null);
        assertThat(LetterPrompts.profileText(p)).contains("Competenze: Power BI, SQL").doesNotContain("PowerBI").doesNotContain("|");
    }

    @Test
    void lannuncioComprendeSoloICampiPresenti() {
        AdItem ad = new AdItem(1L, "s", "S", "Dev Java", null, "Milano", "Testo", true, null, "Indeterminato", "http://x",
                null, null, false, List.of(), false, false, null, null, null, null, null, null);
        String t = LetterPrompts.adText(ad);
        assertThat(t).contains("Titolo: Dev Java", "Località: Milano", "Lavoro da remoto: sì", "Contratto: Indeterminato", "Testo")
                .doesNotContain("Azienda");
    }

    @Test
    void laDescrizioneCompletaHaIlPostoDellEstrattoEUnTetto() {
        AdItem ad = new AdItem(1L, "s", "S", "Dev", null, null, "Estratto breve", false, null, null, "http://x",
                null, null, false, List.of(), false, false, null, null, null, null, null, null);
        String full = "x".repeat(LetterPrompts.MAX_DESCRIPTION_CHARS + 500);
        String t = LetterPrompts.adText(ad, full);
        assertThat(t).contains("Descrizione:\n").doesNotContain("Estratto breve").doesNotContain("(estratto)");
        assertThat(t.length()).isLessThan(LetterPrompts.MAX_DESCRIPTION_CHARS + 100);
        assertThat(LetterPrompts.adText(ad, "  ")).contains("Descrizione (estratto):").contains("Estratto breve");
    }

    @Test
    void ognTipoHaLaSuaVersioneDelPromptELaLetteraResta() {
        assertThat(LetterPrompts.version("COVER")).isEqualTo(LetterPrompts.VERSION);
        assertThat(LetterPrompts.version("FOLLOW_UP")).isNotEqualTo(LetterPrompts.VERSION);
        assertThat(LetterPrompts.version("THANK_YOU")).isNotEqualTo(LetterPrompts.version("FOLLOW_UP"));
        assertThat(LetterPrompts.instructions("COVER", "it", "FORMAL")).isEqualTo(LetterPrompts.instructions("it", "FORMAL"));
    }

    @Test
    void sollecitoERingraziamentoNonInventanoFattiEChiudonoConIlSegnaposto() {
        for (String kind : new String[] {"FOLLOW_UP", "THANK_YOU"}) {
            String ins = LetterPrompts.instructions(kind, "en", "WARM");
            assertThat(ins).contains("inglese", "cordiale", "Non inventare", LetterPrompts.NAME_PLACEHOLDER);
        }
        assertThat(LetterPrompts.task("FOLLOW_UP", "Acme", "", 1)).isEqualTo("Scrivi il messaggio di sollecito per la candidatura all'annuncio di Acme.");
        assertThat(LetterPrompts.task("THANK_YOU", null, "Abbiamo parlato di SQL", 2))
                .contains("ringraziamento", "Abbiamo parlato di SQL", "versione numero 2");
    }
}
