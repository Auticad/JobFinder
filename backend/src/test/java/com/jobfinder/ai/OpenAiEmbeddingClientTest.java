package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Chiamata all'API Embeddings contro un vero server HTTP locale (nessuna rete esterna, nessuna chiave vera). */
class OpenAiEmbeddingClientTest {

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

    private OpenAiEmbeddingClient client(String key) {
        return new OpenAiEmbeddingClient(new AiConfig().claudeRestClient(), key, "text-embedding-3-small",
                "http://127.0.0.1:" + server.getAddress().getPort() + "/", 0.02);
    }

    @Test
    void inviaLaRichiestaGiustaERimetteIVettoriNellOrdineDelleIndicazioni() {
        // la risposta arriva con gli indici invertiti: l'ordine dei vettori deve seguire "index", non la posizione
        response.set("""
                {"object":"list","model":"text-embedding-3-small","data":[
                  {"object":"embedding","index":1,"embedding":[0.0,1.0,0.0]},
                  {"object":"embedding","index":0,"embedding":[1.0,0.0,0.5]}],
                 "usage":{"prompt_tokens":1000,"total_tokens":1000}}
                """);
        OpenAiEmbeddingClient c = client("chiave-di-prova");
        EmbeddingClient.Result r = c.embed(List.of("primo è così", "secondo"));

        assertThat(r.vectors()).hasSize(2);
        assertThat(r.vectors().get(0)).containsExactly(1.0f, 0.0f, 0.5f);
        assertThat(r.vectors().get(1)).containsExactly(0.0f, 1.0f, 0.0f);
        assertThat(r.totalTokens()).isEqualTo(1000);
        // 1000 token a 0,02 $ per milione = 20 milionesimi di dollaro
        assertThat(c.costMicroUsd(1000)).isEqualTo(20);

        assertThat(path.get()).isEqualTo("/v1/embeddings");
        assertThat(headers.get().get("authorization")).isEqualTo("Bearer chiave-di-prova");
        assertThat(headers.get().get("content-type")).contains("application/json");
        assertThat(body.get()).contains("\"model\":\"text-embedding-3-small\"").contains("\"encoding_format\":\"float\"")
                .contains("primo è così").contains("secondo");
        // nella richiesta non ci sono altri dati: solo modello, formato e testi
        assertThat(body.get()).doesNotContain("user");
    }

    @Test
    void senzaChiaveNonEDisponibileENonFaChiamate() {
        OpenAiEmbeddingClient c = client("");
        assertThat(c.available()).isFalse();
        assertThat(c.unavailableReason()).contains("chiave");
        assertThatThrownBy(() -> c.embed(List.of("x"))).isInstanceOf(ApiException.class);
        assertThat(path.get()).isNull();
    }

    @Test
    void laChiaveRifiutataEIlLimiteDiRichiesteHannoMessaggiChiariESenzaLaChiave() {
        OpenAiEmbeddingClient c = client("chiave-segretissima");
        status.set(401);
        response.set("{\"error\":{\"message\":\"Incorrect API key provided: chiave-segretissima\"}}");
        assertThatThrownBy(() -> c.embed(List.of("x"))).isInstanceOf(ApiException.class)
                .hasMessageContaining("rifiutato la chiave").hasMessageNotContaining("chiave-segretissima");
        status.set(429);
        response.set("{\"error\":{\"message\":\"quota\"}}");
        assertThatThrownBy(() -> c.embed(List.of("x"))).isInstanceOf(ApiException.class).hasMessageContaining("saturo");
        status.set(500);
        response.set("{}");
        assertThatThrownBy(() -> c.embed(List.of("x"))).isInstanceOf(ApiException.class).hasMessageContaining("errore");
    }

    @Test
    void unaRispostaIncompletaSiRifiuta() {
        response.set("{\"data\":[{\"index\":0,\"embedding\":[0.1]}],\"usage\":{\"total_tokens\":3}}");
        assertThatThrownBy(() -> client("k").embed(List.of("a", "b"))).isInstanceOf(ApiException.class)
                .hasMessageContaining("incompleta");
        response.set("{\"data\":[{\"index\":5,\"embedding\":[0.1]}],\"usage\":{\"total_tokens\":3}}");
        assertThatThrownBy(() -> client("k").embed(List.of("a"))).isInstanceOf(ApiException.class)
                .hasMessageContaining("incompleta");
    }

    @Test
    void ilServerNonRaggiungibileDaUnErroreChiaro() {
        OpenAiEmbeddingClient c = client("k");
        server.stop(0);
        assertThatThrownBy(() -> c.embed(List.of("x"))).isInstanceOf(ApiException.class).hasMessageContaining("non è raggiungibile");
    }
}
