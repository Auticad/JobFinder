package com.jobfinder.engine.connector;

import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Verifica che la lettura JSON dei connettori funzioni con Jackson 3 (Spring Boot 4):
 * {@code RestClient.body(JsonNode.class)} deve usare {@code tools.jackson.databind.JsonNode}.
 * Non richiede Docker ne rete.
 */
class RemotiveConnectorTest {

    private static final String JSON = """
            {"jobs":[{"id":123,"url":"https://remotive.com/job/123","title":"Backend Java",
            "company_name":"Acme","candidate_required_location":"Italy","job_type":"full_time",
            "salary":"","tags":["java","spring"],"description":"<p>Ciao <b>mondo</b></p>",
            "publication_date":"2026-12-01T10:00:00"}]}
            """;

    @Test
    void leggeLaRispostaJsonConJackson3() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://remotive.com/api/remote-jobs"))
                .andExpect(method(HttpMethod.GET))
                .andRespond(withSuccess(JSON, MediaType.APPLICATION_JSON));

        List<FetchedAd> ads = new RemotiveConnector(builder.build()).download();

        assertThat(ads).hasSize(1);
        FetchedAd ad = ads.get(0);
        assertThat(ad.title()).isEqualTo("Backend Java");
        assertThat(ad.company()).isEqualTo("Acme");
        assertThat(ad.descriptionText()).contains("Ciao").contains("mondo").doesNotContain("<p>");
        server.verify();
    }
}
