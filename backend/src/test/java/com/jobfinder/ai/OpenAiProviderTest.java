package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chiamata all'API di OpenAI contro un vero server HTTP locale (nessuna rete esterna, nessuna chiave vera). */
class OpenAiProviderTest {

    private static final AiPrompt PROMPT = new AiPrompt("Sistema", "Utente è così");

    private HttpServer server;
    private final AtomicReference<Map<String, String>> headers = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();
    private final AtomicReference<String> path = new AtomicReference<>();
    private final AtomicInteger status = new AtomicInteger(200);
    private final AtomicReference<String> response = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/", ex -> {
            // copia dentro il gestore: l'oggetto Headers del server può essere svuotato a scambio chiuso
            Map<String, String> copy = new HashMap<>();
            ex.getRequestHeaders().forEach((k, v) -> copy.put(k.toLowerCase(Locale.ROOT), v.get(0)));
            headers.set(copy);
            path.set(ex.getRequestURI().getPath());
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = response.get().getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders(status.get(), out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    private OpenAiProvider provider(String key, String effort) {
        return new OpenAiProvider(new AiConfig().claudeRestClient(), key, "gpt-6.1-terra",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/", effort, 0.5, 2.5);
    }

    @Test
    void inviaLaRichiestaGiustaELeggeTestoETokenConIlCosto() {
        response.set("""
                {"id":"resp_1","object":"response","status":"completed","model":"gpt-6.1-terra",
                 "output":[{"type":"reasoning","summary":[]},
                           {"type":"message","role":"assistant","content":[
                              {"type":"output_text","text":"Gentile "},{"type":"output_text","text":"selezione."}]}],
                 "usage":{"input_tokens":6000,"output_tokens":500}}
                """);
        OpenAiProvider p = provider("chiave-di-prova", "none");
        AiCompletion c = p.complete(PROMPT, 300);

        assertThat(c.text()).isEqualTo("Gentile selezione.");
        assertThat(c.inputTokens()).isEqualTo(6000);
        assertThat(c.outputTokens()).isEqualTo(500);
        // 6000 token a 0,5 $ + 500 token a 2,5 $ per milione di token = 4250 milionesimi di dollaro
        assertThat(p.costMicroUsd(c)).isEqualTo(4250);

        assertThat(path.get()).isEqualTo("/v1/responses");
        Map<String, String> h = headers.get();
        assertThat(h.get("authorization")).isEqualTo("Bearer chiave-di-prova");
        assertThat(h.get("content-length")).isNotNull();
        assertThat(h.get("transfer-encoding")).isNull();
        assertThat(h.get("upgrade")).isNull();
        assertThat(Integer.parseInt(h.get("content-length"))).isEqualTo(body.get().getBytes(StandardCharsets.UTF_8).length);
        assertThat(body.get()).contains("\"model\":\"gpt-6.1-terra\"", "\"instructions\":\"Sistema\"",
                "\"input\":\"Utente è così\"", "\"max_output_tokens\":300", "\"store\":false",
                "\"reasoning\":{\"effort\":\"none\"}");
        assertThat(body.get()).doesNotContain("max_tokens\"", "temperature");
    }

    @Test
    void senzaLivelloDiRagionamentoIlCampoNonVieneInviato() {
        response.set("{\"output\":[{\"type\":\"message\",\"content\":[{\"type\":\"output_text\",\"text\":\"ok\"}]}],\"usage\":{}}");
        assertThat(provider("k", "  ").complete(PROMPT, 100).text()).isEqualTo("ok");
        assertThat(body.get()).doesNotContain("reasoning");
    }

    @Test
    void unaChiaveRifiutataDiventaUnErroreComprensibileSenzaRivelarla() {
        status.set(401);
        response.set("{\"error\":{\"message\":\"Incorrect API key provided: chiave-segreta\"}}");
        assertThatThrownBy(() -> provider("chiave-segreta", "none").complete(PROMPT, 100))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("rifiutato la chiave")
                .hasMessageNotContaining("chiave-segreta");
    }

    @Test
    void creditoEsauritoDaUnMessaggioDedicato() {
        status.set(429);
        response.set("{\"error\":{\"code\":\"insufficient_quota\"}}");
        assertThatThrownBy(() -> provider("k", "none").complete(PROMPT, 100))
                .isInstanceOf(ApiException.class).hasMessageContaining("credito");
    }

    @Test
    void unaRispostaSenzaTestoEUnErroreEQuellaIncompletaLoDice() {
        response.set("{\"status\":\"completed\",\"output\":[],\"usage\":{\"input_tokens\":5,\"output_tokens\":0}}");
        assertThatThrownBy(() -> provider("k", "none").complete(PROMPT, 100))
                .isInstanceOf(ApiException.class).hasMessageContaining("risposta vuota");
        response.set("{\"status\":\"incomplete\",\"incomplete_details\":{\"reason\":\"max_output_tokens\"},\"output\":[]}");
        assertThatThrownBy(() -> provider("k", "none").complete(PROMPT, 100))
                .isInstanceOf(ApiException.class).hasMessageContaining("fermato prima di finire");
    }

    @Test
    void senzaChiaveNonEDisponibileENonChiamaLaRete() {
        response.set("{}");
        OpenAiProvider p = provider("  ", "none");
        assertThat(p.available()).isFalse();
        assertThat(p.external()).isTrue();
        assertThatThrownBy(() -> p.complete(PROMPT, 100)).isInstanceOf(ApiException.class);
        assertThat(path.get()).isNull();
    }
}
