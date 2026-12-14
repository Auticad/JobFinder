package com.jobfinder.interview;

import com.jobfinder.interview.QuestionBank.Question;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Il contenuto del banco di domande: quantità, livelli, lingue, brevità e coerenza. Un errore qui fa fallire la build. */
class QuestionBankTest {

    private static final QuestionBank BANK = new QuestionBank();
    private static final List<String> TECH_TOPICS = List.of("java", "javascript", "react", "spring-boot", "rest", "db-app",
            "docker", "spring-ai", "rag", "embedding");

    private static List<Question> tech() {
        return BANK.find("tech", null, null);
    }

    @Test
    void cisonoAlmenoCentoDomandeTecnicheEUnaBuonaParteHr() {
        assertThat(tech()).hasSizeGreaterThanOrEqualTo(100);
        assertThat(BANK.find("hr", null, null)).hasSizeGreaterThanOrEqualTo(25);
    }

    @Test
    void tuttiGliArgomentiRichiestiSonoCoperti() {
        Map<String, Long> perTopic = tech().stream().collect(Collectors.groupingBy(Question::topic, Collectors.counting()));
        assertThat(perTopic.keySet()).containsAll(TECH_TOPICS);
        // Java, Spring Boot e gli argomenti del corso hanno una copertura ragionevole
        for (String t : TECH_TOPICS) assertThat(perTopic.get(t)).as(t).isGreaterThanOrEqualTo(7);
        assertThat(BANK.topics().stream().filter(t -> t.kind().equals("hr")).count()).isEqualTo(1);
    }

    @Test
    void ognArgomentoHaTuttiETreILivelliOAlmenoBaseEIntermedio() {
        for (String t : TECH_TOPICS) {
            Set<Integer> levels = BANK.find("tech", t, null).stream().map(Question::level).collect(Collectors.toSet());
            assertThat(levels).as(t).contains(1, 2);
        }
        Set<Integer> all = tech().stream().map(Question::level).collect(Collectors.toSet());
        assertThat(all).containsExactlyInAnyOrder(1, 2, 3);
        // ogni livello ha un numero utile di domande per allenarsi
        for (int level = 1; level <= 3; level++) assertThat(BANK.find("tech", null, level)).as("livello " + level).hasSizeGreaterThanOrEqualTo(20);
    }

    @Test
    void ogniDomandaHaTestiInItalianoEInglese() {
        for (Question q : BANK.all()) {
            for (String lang : QuestionBank.LANGUAGES) {
                assertThat(q.q().get(lang)).as(q.id() + " domanda " + lang).isNotBlank();
                assertThat(q.a().get(lang)).as(q.id() + " risposta " + lang).isNotBlank();
            }
        }
    }

    @Test
    void leRisposteSonoBreviPerUnColloquio() {
        for (Question q : BANK.all()) {
            for (String lang : QuestionBank.LANGUAGES) {
                int words = q.a().get(lang).split("\\s+").length;
                assertThat(words).as(q.id() + " risposta " + lang + " (" + words + " parole)").isBetween(12, 75);
                assertThat(q.q().get(lang).length()).as(q.id() + " domanda " + lang).isLessThanOrEqualTo(200);
            }
        }
    }

    @Test
    void idUniciENessunaDomandaRipetuta() {
        List<String> ids = BANK.all().stream().map(Question::id).toList();
        assertThat(ids).doesNotHaveDuplicates();
        for (String lang : QuestionBank.LANGUAGES) {
            List<String> texts = BANK.all().stream().map(q -> q.q().get(lang).toLowerCase().replaceAll("[^\\p{L}\\p{N}]+", " ").strip()).toList();
            assertThat(texts).as("domande ripetute in " + lang).doesNotHaveDuplicates();
        }
    }

    @Test
    void nessunSegretoNeLinkNeiContenuti() throws Exception {
        for (Question q : BANK.all()) {
            for (String lang : QuestionBank.LANGUAGES) {
                String text = q.q().get(lang) + " " + q.a().get(lang);
                assertThat(text).as(q.id()).doesNotContain("http://").doesNotContain("https://").doesNotContainIgnoringCase("password123");
            }
        }
    }

    @Test
    void ifiltriFunzionano() {
        assertThat(BANK.find("tech", "java", null)).isNotEmpty().allMatch(q -> q.topic().equals("java"));
        assertThat(BANK.find(null, null, 3)).isNotEmpty().allMatch(q -> q.level() == 3);
        assertThat(BANK.find("hr", "java", null)).isEmpty();
        assertThat(BANK.find("", "", null)).hasSameSizeAs(BANK.all());
        assertThat(BANK.byId("java-01")).isPresent();
        assertThat(BANK.byId("non-esiste")).isEmpty();
    }

    @Test
    void unFileNonValidoFaFallireLAvvioConUnMessaggioChiaro(@org.junit.jupiter.api.io.TempDir Path dir) throws Exception {
        Files.writeString(dir.resolve("x.json"), """
                {"topic":"x","kind":"tech","title":{"it":"X","en":"X"},
                 "questions":[{"id":"x-01","level":2,"q":{"it":"Domanda?"},"a":{"it":"Risposta","en":"Answer"}}]}
                """);
        assertThatThrownBy(() -> new QuestionBank("file:" + dir + "/*.json")).isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("x.json").hasMessageContaining("«en»");

        Files.writeString(dir.resolve("x.json"), """
                {"topic":"x","kind":"tech","title":{"it":"X","en":"X"},
                 "questions":[{"id":"y-01","level":2,"q":{"it":"D?","en":"Q?"},"a":{"it":"R","en":"A"}}]}
                """);
        assertThatThrownBy(() -> new QuestionBank("file:" + dir + "/*.json")).hasMessageContaining("y-01");

        Files.writeString(dir.resolve("x.json"), """
                {"topic":"x","kind":"tech","title":{"it":"X","en":"X"},
                 "questions":[{"id":"x-01","level":4,"q":{"it":"D?","en":"Q?"},"a":{"it":"R","en":"A"}}]}
                """);
        assertThatThrownBy(() -> new QuestionBank("file:" + dir + "/*.json")).hasMessageContaining("livello");

        Files.writeString(dir.resolve("x.json"), """
                {"topic":"x","kind":"tech","title":{"it":"X","en":"X"},
                 "questions":[{"id":"x-01","level":1,"q":{"it":"D?","en":"Q?"},"a":{"it":"R","en":"A"}},
                              {"id":"x-01","level":1,"q":{"it":"D2?","en":"Q2?"},"a":{"it":"R","en":"A"}}]}
                """);
        assertThatThrownBy(() -> new QuestionBank("file:" + dir + "/*.json")).hasMessageContaining("duplicata");
    }
}
