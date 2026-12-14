package com.jobfinder.interview;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class InterviewTopicSuggesterTest {

    private static List<String> topics(String text) {
        return InterviewTopicSuggester.suggest(text).stream().map(InterviewTopicSuggester.Suggestion::topic).toList();
    }

    @Test
    void unTestoSenzaTecnologieNonSuggerisceNulla() {
        assertThat(topics("Cerchiamo una persona motivata per il reparto vendite")).isEmpty();
        assertThat(topics(null)).isEmpty();
        assertThat(topics("")).isEmpty();
    }

    @Test
    void javaNonSiTrovaDentroJavascript() {
        assertThat(topics("Esperienza con JavaScript e TypeScript")).containsExactly("javascript");
        assertThat(topics("Sviluppatore Java")).containsExactly("java");
    }

    @Test
    void siRiconosconoPiuArgomentiEIDatiDelLoroTermine() {
        var found = InterviewTopicSuggester.suggest("Java e Spring Boot, database PostgreSQL, API REST, Docker, React");
        assertThat(found.stream().map(InterviewTopicSuggester.Suggestion::topic))
                .contains("java", "spring-boot", "db-app", "rest", "docker", "react");
        var db = found.stream().filter(s -> s.topic().equals("db-app")).findFirst().orElseThrow();
        assertThat(db.matched()).contains("postgresql", "database");
    }

    @Test
    void ilConfrontoIgnoraMaiuscoleEPartiDiParola() {
        assertThat(topics("SPRING BOOT")).contains("spring-boot");
        assertThat(topics("Il progetto è sprinkler")).isEmpty();   // "spring" non è dentro altre parole
    }

    @Test
    void gliArgomentiPiuRichiamatiVengonoPrima() {
        var found = topics("Docker, Kubernetes e container; un po' di JavaScript");
        assertThat(found.get(0)).isEqualTo("docker");
    }

    @Test
    void ogniArgomentoSuggeritoEsisteNelBanco() {
        QuestionBank bank = new QuestionBank();
        for (String topic : InterviewTopicSuggester.TERMS.keySet()) {
            assertThat(bank.find(null, topic, null)).as("argomento " + topic).isNotEmpty();
        }
    }
}
