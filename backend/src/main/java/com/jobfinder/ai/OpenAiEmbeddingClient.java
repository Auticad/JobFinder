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

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * API Embeddings di OpenAI. Usa la stessa chiave dell'IA di testo (OPENAI_API_KEY, solo da ambiente, mai nei log).
 * Nella richiesta vanno solo il modello e i testi: nessun identificativo dell'utente.
 */
@Component
public class OpenAiEmbeddingClient implements EmbeddingClient {

    private static final Logger log = LoggerFactory.getLogger(OpenAiEmbeddingClient.class);
    private static final JsonMapper JSON = JsonMapper.builder().build();

    private final RestClient http;
    private final String apiKey;
    private final String model;
    private final String baseUrl;
    private final double priceMicroPerToken;

    public OpenAiEmbeddingClient(RestClient claudeRestClient,
                                 @Value("${app.ai.openai.api-key:}") String apiKey,
                                 @Value("${app.semantic.model:text-embedding-3-small}") String model,
                                 @Value("${app.ai.openai.base-url:https://api.openai.com}") String baseUrl,
                                 @Value("${app.semantic.price-per-mtok:0.02}") double pricePerMtok) {
        this.http = claudeRestClient;
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.model = model;
        this.baseUrl = baseUrl.endsWith("/") ? baseUrl.substring(0, baseUrl.length() - 1) : baseUrl;
        this.priceMicroPerToken = pricePerMtok;   // dollari per milione di token = milionesimi di dollaro per token
    }

    @Override
    public boolean available() {
        return !apiKey.isEmpty();
    }

    @Override
    public String unavailableReason() {
        return "La chiave dell'API di OpenAI non è configurata su questo portale";
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public long costMicroUsd(int tokens) {
        return Math.round(tokens * priceMicroPerToken);
    }

    @Override
    public Result embed(List<String> inputs) {
        if (!available()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, unavailableReason());
        if (inputs.isEmpty()) return new Result(List.of(), 0, model);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("model", model);
        body.put("input", inputs);
        body.put("encoding_format", "float");
        byte[] payload = JSON.writeValueAsBytes(body);
        JsonNode root;
        try {
            root = http.post().uri(baseUrl + "/v1/embeddings")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
                    .contentType(MediaType.APPLICATION_JSON)
                    .header(HttpHeaders.CONTENT_LENGTH, String.valueOf(payload.length))
                    .body(payload)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (RestClientResponseException e) {
            int status = e.getStatusCode().value();
            log.warn("OpenAI Embeddings: risposta {} ({})", status, shorten(e.getResponseBodyAsString()));
            throw new ApiException(HttpStatus.BAD_GATEWAY, switch (status) {
                case 401, 403 -> "Il servizio di IA ha rifiutato la chiave: controlla la configurazione";
                case 429 -> "Il servizio di IA è saturo o il credito dell'account è esaurito: riprova più tardi";
                default -> "Il servizio di IA ha risposto con un errore: riprova più tardi";
            });
        } catch (RestClientException e) {
            log.warn("OpenAI Embeddings non raggiungibile: {}", e.getClass().getSimpleName());
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA non è raggiungibile: riprova più tardi");
        }
        JsonNode data = root == null ? null : root.path("data");
        if (data == null || !data.isArray() || data.size() != inputs.size()) {
            throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA ha restituito una risposta incompleta");
        }
        // l'ordine dei risultati è quello indicato da "index"
        float[][] ordered = new float[inputs.size()][];
        for (JsonNode item : data) {
            int index = item.path("index").asInt(-1);
            JsonNode emb = item.path("embedding");
            if (index < 0 || index >= ordered.length || !emb.isArray() || emb.isEmpty() || ordered[index] != null) {
                throw new ApiException(HttpStatus.BAD_GATEWAY, "Il servizio di IA ha restituito una risposta incompleta");
            }
            float[] v = new float[emb.size()];
            for (int i = 0; i < v.length; i++) v[i] = (float) emb.get(i).asDouble();
            ordered[index] = v;
        }
        List<float[]> vectors = new ArrayList<>(ordered.length);
        for (float[] v : ordered) vectors.add(v);
        int tokens = root.path("usage").path("total_tokens").asInt(root.path("usage").path("prompt_tokens").asInt(0));
        return new Result(vectors, tokens, root.path("model").asText(model));
    }

    private static String shorten(String s) {
        if (s == null) return "";
        return s.length() <= 300 ? s : s.substring(0, 300) + "…";
    }
}
