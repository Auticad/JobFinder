package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API Responses di OpenAI. La chiave (OPENAI_API_KEY) si legge solo dall'ambiente e non viene mai scritta nei log.
 * Il testo inviato lascia il portale: serve il consenso dell'utente (vedi {@link AiService}).
 * <p>
 * La richiesta chiede {@code store:false} (la risposta non viene conservata nello spazio dell'account) e, se
 * configurato, un livello di ragionamento (di default "none": i token di ragionamento sono pagati come output e
 * consumerebbero il tetto di {@code max_output_tokens} lasciando la lettera vuota).
 */
@Component
public class OpenAiProvider implements AiProvider {

    private static final Logger log = LoggerFactory.getLogger(OpenAiProvider.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final String reasoningEffort;
    private final double priceInputPerMtok;
    private final double priceOutputPerMtok;

    public OpenAiProvider(RestClient claudeRestClient,
                          @Value("${app.ai.openai.api-key:}") String apiKey,
                          @Value("${app.ai.openai.model:gpt-6.1-terra}") String model,
                          @Value("${app.ai.openai.base-url:https://api.openai.com}") String baseUrl,
                          @Value("${app.ai.openai.reasoning-effort:none}") String reasoningEffort,
                          @Value("${app.ai.openai.price-input-per-mtok:0.5}") double priceInputPerMtok,
                          @Value("${app.ai.openai.price-output-per-mtok:2.5}") double priceOutputPerMtok) {
        this.http = claudeRestClient;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.reasoningEffort = reasoningEffort == null ? "" : reasoningEffort.trim();
        this.priceInputPerMtok = priceInputPerMtok;
        this.priceOutputPerMtok = priceOutputPerMtok;
    }

    @Override
    public String id() { return "openai"; }

    @Override
    public boolean available() { return !apiKey.isEmpty(); }

    @Override
    public String unavailableReason() {
        return "La chiave dell'API di OpenAI non è configurata su questo portale";
    }

    @Override
    public boolean external() { return true; }

    @Override
    public String model() { return model; }

    @Override
    public AiCompletion complete(AiPrompt prompt, int maxOutputTokens) {
        if (!available()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, unavailableReason());
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("instructions", prompt.system());
        body.put("input", prompt.user());
        body.put("max_output_tokens", maxOutputTokens);
        body.put("store", false);
        if (!reasoningEffort.isEmpty()) body.put("reasoning", Map.of("effort", reasoningEffort));
        byte[] payload = JSON.writeValueAsBytes(body);
        JsonNode root;
        try {
            root = http.post().uri(baseUrl + "/v1/responses")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    // lunghezza dichiarata in modo esplicito (vedi ClaudeAiProvider): niente trasferimento a blocchi
                    .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(payload.length))
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("OpenAI API: risposta {} ({})", status, shorten(e.getResponseBodyAsString()));
            throw new ApiException(HttpStatus.BAD_GATEWAY, switch (status) {
                case 401, 403 -> "Il servizio di IA ha rifiutato la chiave: controlla la configurazione";
                case 429 -> "Il servizio di IA è saturo o il credito dell'account è esaurito: riprova più tardi";
                default -> "Il servizio di IA ha risposto con un errore: riprova più tardi";
            });
        } catch (RestClientException e) {
            log.warn("OpenAI API non raggiungibile: {}", e.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA non è raggiungibile: riprova più tardi");
        }
        StringBuilder text = new StringBuilder();
        if (root != null) {
            for (JsonNode item : root.path("output")) {
                if (!"message".equals(item.path("type").asText())) continue;
                for (JsonNode part : item.path("content")) {
                    if ("output_text".equals(part.path("type").asText())) text.append(part.path("text").asText(""));
                }
            }
        }
        if (text.toString().isBlank()) {
            boolean incomplete = root != null && "incomplete".equals(root.path("status").asText());
            throw new ApiException(HttpStatus.BAD_GATEWAY, incomplete
                    ? "Il servizio di IA si è fermato prima di finire la risposta: riprova"
                    : "Il servizio di IA ha restituito una risposta vuota");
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
