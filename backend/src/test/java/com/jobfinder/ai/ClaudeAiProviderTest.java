package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/** Chiamata all'API di Claude simulata (nessuna rete, nessuna chiave vera). */
class ClaudeAiProviderTest {

    private static final AiPrompt PROMPT = new AiPrompt("Sistema", "Utente");

    private static ClaudeAiProvider provider(RestClient.Builder builder, String key) {
        return new ClaudeAiProvider(builder.build(), key, "claude-sonnet-5-5", "https://api.example.test/", "2023-06-01", 2.0, 10.0);
    }

    @Test
    void inviaLaRichiestaELeggeTestoETokenConIlCosto() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.example.test/v1/messages"))
                .andExpect(method(HttpMethod.POST))
                .andExpect(header("x-api-key", "chiave-di-prova"))
                .andExpect(header("anthropic-version", "2023-06-01"))
                .andExpect(jsonPath("$.model").value("claude-sonnet-5-5"))
                .andExpect(jsonPath("$.max_tokens").value(300))
                .andExpect(jsonPath("$.system").value("Sistema"))
                .andExpect(jsonPath("$.messages[0].role").value("user"))
                .andExpect(jsonPath("$.messages[0].content").value("Utente"))
                .andRespond(withSuccess("""
                        {"id":"msg_1","type":"message","role":"assistant","model":"claude-sonnet-5-5",
                         "content":[{"type":"text","text":"Gentile "},{"type":"text","text":"selezione."}],
                         "usage":{"input_tokens":1000,"output_tokens":500}}
                        """, MediaType.APPLICATION_JSON));

        ClaudeAiProvider p = provider(builder, "chiave-di-prova");
        AiCompletion c = p.complete(PROMPT, 300);

        assertThat(c.text()).isEqualTo("Gentile selezione.");
        assertThat(c.inputTokens()).isEqualTo(1000);
        assertThat(c.outputTokens()).isEqualTo(500);
        // 1000 token a 2 $ + 500 token a 10 $ per milione di token = 7000 milionesimi di dollaro
        assertThat(p.costMicroUsd(c)).isEqualTo(7000);
        server.verify();
    }

    @Test
    void unaChiaveRifiutataDiventaUnErroreComprensibileSenzaRivelarla() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.example.test/v1/messages"))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED).contentType(MediaType.APPLICATION_JSON)
                        .body("{\"type\":\"error\",\"error\":{\"type\":\"authentication_error\",\"message\":\"invalid x-api-key\"}}"));

        assertThatThrownBy(() -> provider(builder, "chiave-segreta").complete(PROMPT, 100))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("rifiutato la chiave")
                .hasMessageNotContaining("chiave-segreta")
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_GATEWAY));
    }

    @Test
    void unaRispostaSenzaTestoEUnErrore() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        server.expect(requestTo("https://api.example.test/v1/messages"))
                .andRespond(withSuccess("{\"content\":[],\"usage\":{\"input_tokens\":5,\"output_tokens\":0}}",
                        MediaType.APPLICATION_JSON));
        assertThatThrownBy(() -> provider(builder, "k").complete(PROMPT, 100))
                .isInstanceOf(ApiException.class).hasMessageContaining("risposta vuota");
    }

    @Test
    void senzaChiaveNonEDisponibileENonChiamaLaRete() {
        RestClient.Builder builder = RestClient.builder();
        MockRestServiceServer server = MockRestServiceServer.bindTo(builder).build();
        ClaudeAiProvider p = provider(builder, "  ");
        assertThat(p.available()).isFalse();
        assertThatThrownBy(() -> p.complete(PROMPT, 100)).isInstanceOf(ApiException.class);
        server.verify();
    }
}
