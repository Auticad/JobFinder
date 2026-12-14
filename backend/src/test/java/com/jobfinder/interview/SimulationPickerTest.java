package com.jobfinder.interview;

import com.jobfinder.interview.QuestionBank.Question;
import org.junit.jupiter.api.Test;

import java.util.HashSet;
import java.util.List;
import java.util.Random;
import java.util.Set;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/** Scelta delle domande di una simulazione: tipi, argomenti, livelli, varietà e domande già sapute. */
class SimulationPickerTest {

    private static final QuestionBank BANK = new QuestionBank();

    private static List<Question> pick(String kind, List<String> topics, int level, int count, boolean skipKnown, Set<String> known, long seed) {
        return SimulationPicker.pick(BANK, kind, topics, level, count, skipKnown, known, new Random(seed));
    }

    @Test
    void ilColloquioMistoHaUnTerzoDiHrEPartePerPrima() {
        List<Question> q = pick("mixed", List.of(), 0, 6, false, Set.of(), 1);
        assertThat(q).hasSize(6);
        assertThat(q.stream().filter(x -> x.kind().equals("hr"))).hasSize(2);
        assertThat(q.subList(0, 2)).allMatch(x -> x.kind().equals("hr"));
        assertThat(q.subList(2, 6)).allMatch(x -> x.kind().equals("tech"));
        assertThat(q.stream().map(Question::id).collect(Collectors.toSet())).hasSize(6);
    }

    @Test
    void soloTecnicheOSoloHr() {
        assertThat(pick("tech", List.of(), 0, 8, false, Set.of(), 2)).hasSize(8).allMatch(x -> x.kind().equals("tech"));
        assertThat(pick("hr", List.of(), 0, 5, false, Set.of(), 3)).hasSize(5).allMatch(x -> x.kind().equals("hr"));
    }

    @Test
    void gliArgomentiScelti_siRispettano() {
        List<Question> q = pick("tech", List.of("java", "rest"), 0, 6, false, Set.of(), 4);
        assertThat(q).hasSize(6);
        assertThat(q).allMatch(x -> x.topic().equals("java") || x.topic().equals("rest"));
        assertThat(q.stream().map(Question::topic).collect(Collectors.toSet())).containsExactlyInAnyOrder("java", "rest");
    }

    @Test
    void ilLivelloScelto_siRispetta() {
        assertThat(pick("mixed", List.of(), 3, 6, false, Set.of(), 5)).isNotEmpty().allMatch(x -> x.level() == 3);
    }

    @Test
    void senzaFiltriLeDomandeTecnicheSonoDiArgomentiDiversi() {
        List<Question> q = pick("tech", List.of(), 0, 10, false, Set.of(), 6);
        assertThat(q.stream().map(Question::topic).collect(Collectors.toSet())).hasSize(10);
    }

    @Test
    void conPochiArgomentiPiuDomande_siGiraTraGliArgomenti() {
        List<Question> q = pick("tech", List.of("java", "react"), 0, 6, false, Set.of(), 7);
        long java = q.stream().filter(x -> x.topic().equals("java")).count();
        assertThat(java).isEqualTo(3);
    }

    @Test
    void leDomandeGiaSapute_siEvitanoSoloSeRichiestoEPoiSiUsanoPerCompletare() {
        Set<String> allButThree = new HashSet<>();
        List<Question> java = BANK.find("tech", "java", null);
        for (int i = 3; i < java.size(); i++) allButThree.add(java.get(i).id());
        List<Question> q = pick("tech", List.of("java"), 0, 5, true, allButThree, 8);
        assertThat(q).hasSize(5);
        assertThat(q.stream().map(Question::id).limit(3)).containsExactlyInAnyOrder(java.get(0).id(), java.get(1).id(), java.get(2).id());
        // senza la richiesta le domande sapute restano possibili
        Set<String> all = java.stream().map(Question::id).collect(Collectors.toSet());
        assertThat(pick("tech", List.of("java"), 0, 5, false, all, 8)).hasSize(5);
    }

    @Test
    void conPocheDomandeDisponibili_siRestituisceQuelloCheCe() {
        // il livello 3 di embedding ha 3 domande
        List<Question> q = pick("tech", List.of("embedding"), 3, 10, false, Set.of(), 9);
        assertThat(q).hasSize(3);
    }

    @Test
    void stessaSceltaCasualeStessoEsito() {
        assertThat(pick("mixed", List.of(), 0, 7, false, Set.of(), 42)).isEqualTo(pick("mixed", List.of(), 0, 7, false, Set.of(), 42));
    }
}
