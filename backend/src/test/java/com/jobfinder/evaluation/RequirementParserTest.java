package com.jobfinder.evaluation;

import com.jobfinder.common.ApiException;
import com.jobfinder.evaluation.RequirementParser.Parsed;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RequirementParserTest {

    private static final String AD = """
            Titolo: Sviluppatore Java
            Azienda: Acme
            Descrizione (estratto):
            Cerchiamo uno sviluppatore con ottima conoscenza di Java e Spring Boot.
            Requisiti: laurea in informatica; esperienza con PostgreSQL. Gradita la conoscenza di Docker.
            """;

    @Test
    void leggeIRequisitiConCitazioneVerificata() {
        String json = """
                {"requirements":[
                 {"label":"Java","type":"MUST","terms":["Java","JDK"],"quote":"ottima conoscenza di Java e Spring Boot"},
                 {"label":"Docker","type":"NICE","terms":["Docker"],"quote":"Gradita la conoscenza di Docker"}]}""";
        Parsed p = RequirementParser.parse(json, AD);
        assertThat(p.dropped()).isZero();
        assertThat(p.requirements()).hasSize(2);
        assertThat(p.requirements().get(0).type()).isEqualTo("MUST");
        assertThat(p.requirements().get(0).terms()).containsExactly("Java", "JDK");
        assertThat(p.requirements().get(1).type()).isEqualTo("NICE");
    }

    @Test
    void unRequisitoConCitazioneInventataVieneScartato() {
        String json = """
                {"requirements":[
                 {"label":"Java","type":"MUST","terms":["Java"],"quote":"ottima conoscenza di Java"},
                 {"label":"Kubernetes","type":"MUST","terms":["Kubernetes"],"quote":"esperienza con Kubernetes in produzione"}]}""";
        Parsed p = RequirementParser.parse(json, AD);
        assertThat(p.requirements()).extracting(RequirementParser.Requirement::label).containsExactly("Java");
        assertThat(p.dropped()).isEqualTo(1);
    }

    @Test
    void laRispostaPuoEssereInUnRecintoDiCodiceOAvereTestoIntorno() {
        String json = "Ecco:\n```json\n{\"requirements\":[{\"label\":\"SQL\",\"type\":\"MUST\",\"terms\":[\"PostgreSQL\"],\"quote\":\"esperienza con PostgreSQL\"}]}\n```";
        assertThat(RequirementParser.parse(json, AD).requirements()).hasSize(1);
    }

    @Test
    void tipoSconosciutoDiventaGradito() {
        String json = "{\"requirements\":[{\"label\":\"Java\",\"type\":\"boh\",\"terms\":[\"Java\"],\"quote\":\"conoscenza di Java\"}]}";
        assertThat(RequirementParser.parse(json, AD).requirements().get(0).type()).isEqualTo("NICE");
    }

    @Test
    void senzaTerminiSiUsaLEtichetta() {
        String json = "{\"requirements\":[{\"label\":\"Docker\",\"type\":\"NICE\",\"terms\":[],\"quote\":\"conoscenza di Docker\"}]}";
        assertThat(RequirementParser.parse(json, AD).requirements().get(0).terms()).containsExactly("Docker");
    }

    @Test
    void doppioniVociVuoteEEccessiVengonoRipuliti() {
        StringBuilder sb = new StringBuilder("{\"requirements\":[");
        sb.append("{\"label\":\"Java\",\"type\":\"MUST\",\"terms\":[\"Java\",\"java\",\"\"],\"quote\":\"conoscenza di Java\"},");
        sb.append("{\"label\":\"JAVA\",\"type\":\"MUST\",\"terms\":[\"Java\"],\"quote\":\"conoscenza di Java\"},");
        sb.append("{\"label\":\"\",\"type\":\"MUST\",\"terms\":[\"x\"],\"quote\":\"conoscenza di Java\"}");
        sb.append("]}");
        Parsed p = RequirementParser.parse(sb.toString(), AD);
        assertThat(p.requirements()).hasSize(1);
        assertThat(p.requirements().get(0).terms()).containsExactly("Java");
        assertThat(p.dropped()).isEqualTo(2);
    }

    @Test
    void nonPiuDiQuindiciRequisiti() {
        StringBuilder sb = new StringBuilder("{\"requirements\":[");
        for (int i = 0; i < 20; i++) {
            sb.append(i > 0 ? "," : "").append("{\"label\":\"Java ").append(i).append("\",\"type\":\"MUST\",\"terms\":[\"Java\"],\"quote\":\"conoscenza di Java\"}");
        }
        sb.append("]}");
        Parsed p = RequirementParser.parse(sb.toString(), AD);
        assertThat(p.requirements()).hasSize(RequirementParser.MAX_REQUIREMENTS);
        assertThat(p.dropped()).isEqualTo(5);
    }

    @Test
    void elencoVuotoEValidoMaRispostaIllegibileNo() {
        assertThat(RequirementParser.parse("{\"requirements\":[]}", AD).requirements()).isEmpty();
        assertThatThrownBy(() -> RequirementParser.parse("non è json", AD)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> RequirementParser.parse("{\"altro\":1}", AD)).isInstanceOf(ApiException.class);
        assertThatThrownBy(() -> RequirementParser.parse(null, AD)).isInstanceOf(ApiException.class);
    }
}
