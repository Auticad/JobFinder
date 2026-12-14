package com.jobfinder.interview;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Lettura del giudizio del modello su una simulazione: è un dato non fidato, va limitato e controllato. */
class SimulationParserTest {

    private static final String OK = """
            {"items":[{"n":1,"score":9,"covered":["a"],"missing":[],"mistakes":[],"advice":"Bene."},
                      {"n":3,"score":4,"covered":[],"missing":["x","y"],"mistakes":["z"],"advice":"Studia."}],
             "summary":{"strengths":["s1"],"weaknesses":["w1","w2"],"advice":"Parti da JDBC."}}""";

    @Test
    void leggeGliElementiEIlRiepilogo() {
        SimulationParser.Parsed p = SimulationParser.parse(OK, Set.of(1, 2, 3));
        assertThat(p.items()).containsOnlyKeys(1, 3);
        assertThat(p.items().get(1).score()).isEqualTo(9);
        assertThat(p.items().get(1).verdict()).isEqualTo("STRONG");
        assertThat(p.items().get(3).verdict()).isEqualTo("WEAK");
        assertThat(p.items().get(3).missing()).containsExactly("x", "y");
        assertThat(p.summary().weaknesses()).containsExactly("w1", "w2");
        assertThat(p.summary().advice()).isEqualTo("Parti da JDBC.");
    }

    @Test
    void ignoraNumeriNonAttesiEDuplicati() {
        String raw = "{\"items\":[{\"n\":7,\"score\":10},{\"n\":1,\"score\":6},{\"n\":1,\"score\":2}]}";
        SimulationParser.Parsed p = SimulationParser.parse(raw, Set.of(1, 2));
        assertThat(p.items()).containsOnlyKeys(1);
        assertThat(p.items().get(1).score()).isEqualTo(6);   // vale il primo
        assertThat(p.summary().strengths()).isEmpty();
    }

    @Test
    void limitaPunteggiListeETesti() {
        String many = "[\"1\",\"2\",\"3\",\"4\",\"5\"]";
        String raw = "{\"items\":[{\"n\":1,\"score\":\"15\",\"covered\":" + many + ",\"advice\":\"" + "x".repeat(900) + "\"}],"
                + "\"summary\":{\"strengths\":" + many + ",\"advice\":\"" + "y".repeat(2000) + "\"}}";
        SimulationParser.Parsed p = SimulationParser.parse(raw, Set.of(1));
        assertThat(p.items().get(1).score()).isEqualTo(10);
        assertThat(p.items().get(1).covered()).hasSize(SimulationParser.MAX_ITEMS);
        assertThat(p.items().get(1).advice()).hasSize(SimulationParser.MAX_ADVICE_CHARS);
        assertThat(p.summary().strengths()).hasSize(SimulationParser.MAX_SUMMARY_ITEMS);
        assertThat(p.summary().advice()).hasSize(SimulationParser.MAX_SUMMARY_ADVICE_CHARS);
    }

    @Test
    void tollerantiAlTestoAttornoAlJson() {
        String raw = "Ecco:\n```json\n{\"items\":[{\"n\":\"2\",\"score\":5.4}]}\n```";
        SimulationParser.Parsed p = SimulationParser.parse(raw, Set.of(2));
        assertThat(p.items().get(2).score()).isEqualTo(5);
        assertThat(p.items().get(2).verdict()).isEqualTo("PARTIAL");
    }

    @Test
    void elementiSenzaPunteggioValidoSiScartanoESeNonResta_nulla_errore() {
        assertThatThrownBy(() -> SimulationParser.parse("{\"items\":[{\"n\":1,\"score\":\"molto\"},{\"n\":2}]}", Set.of(1, 2)))
                .isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SimulationParser.parse("non è json", Set.of(1))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SimulationParser.parse("{\"items\":[]}", Set.of(1))).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> SimulationParser.parse(null, Set.of(1))).isInstanceOf(ApiException.class);
    }
}
