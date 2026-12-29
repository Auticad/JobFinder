package com.jobfinder.ai;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;
import com.jobfinder.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

import java.util.List;
import java.util.Map;

/**
 * API Messages di Anthropic. La chiave (APP_ANTHROPIC_API_KEY) si legge solo dall'ambiente e non viene mai
 * scritta nei log. Il testo inviato lascia il portale: serve il consenso dell'utente (vedi {@link AiService}).
 */
@Component
public class ClaudeAiProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(ClaudeAiProvider.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final String apiVersion;
    private final double priceInputPerMtok;
    private final double priceOutputPerMtok;

    public ClaudeAiProvider(RestClient claudeRestClient,
                            @Value("${app.ai.claude.api-key:}") String apiKey,
                            @Value("${app.ai.claude.model:claude-sonnet-5-5}") String model,
                            @Value("${app.ai.claude.base-url:https://api.anthropic.com}") String baseUrl,
                            @Value("${app.ai.claude.api-version:2026-10-21}") String apiVersion,
                            @Value("${app.ai.claude.price-input-per-mtok:2.0}") double priceInputPerMtok,
                            @Value("${app.ai.claude.price-output-per-mtok:10.0}") double priceOutputPerMtok) {
        this.http = claudeRestClient;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.apiVersion = apiVersion;
        this.priceInputPerMtok = priceInputPerMtok;
        this.priceOutputPerMtok = priceOutputPerMtok;
    }

    @Override
    public String id() { return "claude"; }

    @Override
    public boolean available() { return !apiKey.isEmpty(); }

    @Override
    public String unavailableReason() {
        return "La chiave dell'API di Claude non è configurata su questo portale";
    }

    @Override
    public boolean external() { return true; }

    @Override
    public String model() { return model; }

    @Override
    public AiCompletion complete(AiPrompt prompt, int maxOutputTokens) {
        if (!available()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, unavailableReason());
        Map<String, Object> body = Map.of(
                "model", model,
                "max_tokens", maxOutputTokens,
                "system", prompt.system(),
                "messages", List.of(Map.of("role", "user", "content", prompt.user())));
        byte[] payload = JSON.writeValueAsBytes(body);
        JsonNode root;
        try {
            root = http.post().uri(baseUrl + "/v1/messages")
                    .header("x-api-key", apiKey)
                    .header("anthropic-version", apiVersion)
                    .contentType(MediaType.APPLICATION_JSON)
                    // lunghezza dichiarata in modo esplicito: con il client JDK, se non è nelle intestazioni prima della scrittura,
                    // la richiesta parte a blocchi (Transfer-Encoding: chunked)
                    .header(org.springframework.http.HttpHeaders.CONTENT_LENGTH, String.valueOf(payload.length))
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("Claude API: risposta {} ({})", status, shorten(e.getResponseBodyAsString()));
            throw new ApiException(HttpStatus.BAD_GATEWAY, switch (status) {
                case 401, 403 -> "Il servizio di IA ha rifiutato la chiave: controlla la configurazione";
                case 429 -> "Il servizio di IA è momentaneamente saturo: riprova tra poco";
                default -> "Il servizio di IA ha risposto con un errore: riprova più tardi";
            });
        } catch (RestClientException e) {
            log.warn("Claude API non raggiungibile: {}", e.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA non è raggiungibile: riprova più tardi");
        }
        StringBuilder text = new StringBuilder();
        if (root != null) {
            for (JsonNode block : root.path("content")) {
                if ("text".equals(block.path("type").asText())) text.append(block.path("text").asText(""));
            }
        }
        if (text.toString().isBlank()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA ha restituito una risposta vuota");
        }
        return new AiCompletion(text.toString().strip(), root.path("model").asText(model),
                root.path("usage").path("input_tokens").asInt(0), root.path("usage").path("output_tokens").asInt(0));
    }

    @Override
    public long costMicroUsd(AiCompletion c) {
        return Math.round(c.inputTokens() * priceInputPerMtok + c.outputTokens() * priceOutputPerMtok);
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() <= 300 ? s : s.substring(0, 300) + "…";
    }
}
