package com.jobfinder.interview;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Lettura del giudizio del modello: punteggio limitato, liste con tetto, giudizio deciso dal programma. */
class AnswerReviewParserTest {

    @Test
    void leggeUnGiudizioCompleto() {
        var r = AnswerReviewParser.parse("""
                {"score":8,"covered":["Dice che JDBC apre una connessione"],"missing":["Non cita i pool"],
                 "mistakes":[],"advice":"Fai un esempio."}""");
        assertThat(r.score()).isEqualTo(8);
        assertThat(r.verdict()).isEqualTo("STRONG");
        assertThat(r.covered()).containsExactly("Dice che JDBC apre una connessione");
        assertThat(r.missing()).containsExactly("Non cita i pool");
        assertThat(r.mistakes()).isEmpty();
        assertThat(r.advice()).isEqualTo("Fai un esempio.");
    }

    @Test
    void ilGiudizioSintenticoLoDecideIlProgrammaDalPunteggio() {
        assertThat(AnswerReviewParser.verdict(10)).isEqualTo("STRONG");
        assertThat(AnswerReviewParser.verdict(8)).isEqualTo("STRONG");
        assertThat(AnswerReviewParser.verdict(7)).isEqualTo("PARTIAL");
        assertThat(AnswerReviewParser.verdict(5)).isEqualTo("PARTIAL");
        assertThat(AnswerReviewParser.verdict(4)).isEqualTo("WEAK");
        assertThat(AnswerReviewParser.verdict(0)).isEqualTo("WEAK");
        // un campo "verdict" scritto dal modello viene ignorato
        assertThat(AnswerReviewParser.parse("{\"score\":2,\"verdict\":\"STRONG\"}").verdict()).isEqualTo("WEAK");
    }

    @Test
    void ilPunteggioFuoriScalaVieneLimitatoEQuelloTestualeAccettato() {
        assertThat(AnswerReviewParser.parse("{\"score\":42}").score()).isEqualTo(10);
        assertThat(AnswerReviewParser.parse("{\"score\":-3}").score()).isZero();
        assertThat(AnswerReviewParser.parse("{\"score\":\"6\"}").score()).isEqualTo(6);
        assertThat(AnswerReviewParser.parse("{\"score\":6.6}").score()).isEqualTo(7);
    }

    @Test
    void accettaTestoIntornoAlJsonEMarkdown() {
        var r = AnswerReviewParser.parse("Ecco il giudizio:\n```json\n{\"score\":5}\n```\nSpero sia utile.");
        assertThat(r.score()).isEqualTo(5);
    }

    @Test
    void leListeHannoUnTettoEIlTestoViene_Pulito() {
        String many = "[\"a\",\"b\",\"c\",\"d\",\"e\",\"f\"]";
        var r = AnswerReviewParser.parse("{\"score\":5,\"covered\":" + many + ",\"missing\":[\"\",\"  \",\"x\"],\"advice\":\"" + "y".repeat(900) + "\"}");
        assertThat(r.covered()).hasSize(AnswerReviewParser.MAX_ITEMS);
        assertThat(r.missing()).containsExactly("x");
        assertThat(r.advice()).hasSize(AnswerReviewParser.MAX_ADVICE_CHARS);
        var long1 = AnswerReviewParser.parse("{\"score\":5,\"mistakes\":[\"" + "z".repeat(1000) + "\"]}");
        assertThat(long1.mistakes().get(0)).hasSize(AnswerReviewParser.MAX_ITEM_CHARS);
    }

    @Test
    void campiMancantiOTipiSbagliatiNonFannoDanni() {
        var r = AnswerReviewParser.parse("{\"score\":5,\"covered\":\"non una lista\",\"missing\":{\"a\":1}}");
        assertThat(r.covered()).isEmpty();
        assertThat(r.missing()).isEmpty();
        assertThat(r.advice()).isEmpty();
    }

    @Test
    void senzaPunteggioValidoLaRispostaEInutilizzabile() {
        for (String bad : new String[]{"", "ciao", "{}", "{\"score\":\"alto\"}", "{\"score\":null}", "[1,2]", "{\"score\":", "{\"score\":true}"}) {
            assertThatThrownBy(() -> AnswerReviewParser.parse(bad)).as(bad).isInstanceOf(ApiException.class);
        }
    }
}
