package com.jobfinder.engine.connector;

import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Remotive: offerte di lavoro da remoto. API pubblica senza chiave.
 * Condizioni della fonte: massimo ~4 richieste al giorno, link all'annuncio su Remotive e citazione della fonte.
 * Per questo l'elenco completo viene scaricato al massimo ogni 6 ore e condiviso tra tutti i robot.
 */
@Component
public class RemotiveConnector extends CachedConnector {

    private static final String URL = "https://remotive.com/api/remote-jobs";
    private final RestClient http;

    public RemotiveConnector(RestClient sourcesRestClient) {
        super(Duration.ofHours(6));
        this.http = sourcesRestClient;
    }

    @Override
    public String code() {
        return "REMOTIVE";
    }

    @Override
    protected List<FetchedAd> download() {
        JsonNode root = http.get().uri(URL).retrieve().body(JsonNode.class);
        List<FetchedAd> ads = new ArrayList<>();
        if (root == null || !root.has("jobs")) return ads;
        for (JsonNode j : root.get("jobs")) {
            String jobType = j.path("job_type").asText("");
            List<String> tags = new ArrayList<>();
            j.path("tags").forEach(t -> tags.add(t.asText()));
            ads.add(new FetchedAd(
                    j.path("id").asText(),
                    j.path("url").asText(),
                    j.path("title").asText(),
                    blankToNull(j.path("company_name").asText(null)),
                    blankToNull(j.path("candidate_required_location").asText(null)),
                    TextUtils.htmlToText(j.path("description").asText("")),
                    true,
                    blankToNull(j.path("salary").asText(null)),
                    blankToNull(jobType.replace('_', ' ')),
                    contract(jobType),
                    null,
                    tags,
                    parseDate(j.path("publication_date").asText(null))));
        }
        return ads;
    }

    private static AdContract contract(String jobType) {
        return switch (jobType) {
            case "internship" -> AdContract.INTERNSHIP;
            case "freelance", "contract" -> AdContract.FREELANCE;
            case "full_time" -> AdContract.FULL_TIME;
            case "part_time" -> AdContract.PART_TIME;
            default -> null;
        };
    }

    private static LocalDateTime parseDate(String s) {
        try {
            return s == null ? null : LocalDateTime.parse(s);
        } catch (Exception e) {
            return null;
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
