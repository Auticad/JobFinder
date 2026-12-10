package com.jobfinder.ai;

import com.sun.net.httpserver.HttpServer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicReference;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova la richiesta vera su un server HTTP locale (non un finto client): deve arrivare in HTTP/1.1, con Content-Length
 * e senza trasferimento a blocchi né passaggio a h2c. Un difetto di questo tipo non si vede con MockRestServiceServer.
 */
class ClaudeAiProviderWireTest {

    private HttpServer server;
    // copia delle intestazioni fatta dentro il gestore: l'oggetto Headers del server può essere svuotato a scambio chiuso
    private final AtomicReference<java.util.Map<String, String>> headers = new AtomicReference<>();
    private final AtomicReference<String> body = new AtomicReference<>();

    @BeforeEach
    void start() throws Exception {
        server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        server.createContext("/v1/messages", ex -> {
            java.util.Map<String, String> copy = new java.util.HashMap<>();
            ex.getRequestHeaders().forEach((k, v) -> copy.put(k.toLowerCase(java.util.Locale.ROOT), v.get(0)));
            headers.set(copy);
            body.set(new String(ex.getRequestBody().readAllBytes(), StandardCharsets.UTF_8));
            byte[] out = "{\"model\":\"m\",\"content\":[{\"type\":\"text\",\"text\":\"ok\"}],\"usage\":{\"input_tokens\":1,\"output_tokens\":2}}"
                    .getBytes(StandardCharsets.UTF_8);
            ex.getResponseHeaders().add("content-type", "application/json");
            ex.sendResponseHeaders(200, out.length);
            ex.getResponseBody().write(out);
            ex.close();
        });
        server.start();
    }

    @AfterEach
    void stop() {
        server.stop(0);
    }

    @Test
    void laRichiestaPartConContentLengthSenzaBlocchiNeH2c() {
        ClaudeAiProvider p = new ClaudeAiProvider(new AiConfig().claudeRestClient(), "chiave", "claude-sonnet-5-5",
                "http://127.0.0.1:" + server.getAddress().getPort(), "2026-10-21", 2.0, 10.0);
        AiCompletion c = p.complete(new AiPrompt("sistema", "utente è così"), 100);

        assertThat(c.text()).isEqualTo("ok");
        assertThat(headers.get().get("content-length")).isNotNull();
        assertThat(headers.get().get("transfer-encoding")).isNull();
        assertThat(headers.get().get("upgrade")).isNull();
        assertThat(headers.get().get("x-api-key")).isEqualTo("chiave");
        assertThat(headers.get().get("anthropic-version")).isEqualTo("2026-10-21");
        assertThat(body.get()).contains("\"model\":\"claude-sonnet-5-5\"", "\"max_tokens\":100", "utente è così");
        assertThat(Integer.parseInt(headers.get().get("content-length")))
                .isEqualTo(body.get().getBytes(StandardCharsets.UTF_8).length);
    }
}
