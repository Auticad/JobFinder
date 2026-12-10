package com.jobfinder.engine.connector;

import tools.jackson.databind.JsonNode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Arbeitnow: job board europeo (soprattutto Germania). API pubblica senza chiave, senza ricerca:
 * si leggono le pagine più recenti (300 annunci l'una) e si filtra nel motore.
 * Condizioni della fonte: non abusare e linkare il sito. Cache di 1 ora condivisa tra i robot.
 */
@Component
public class ArbeitnowConnector extends CachedConnector {

    private static final String URL = "https://www.arbeitnow.com/api/job-board-api?page={page}";
    private static final int PAGES = 3;
    private final RestClient http;

    public ArbeitnowConnector(RestClient sourcesRestClient) {
        super(Duration.ofHours(1));
        this.http = sourcesRestClient;
    }

    @Override
    public String code() {
        return "ARBEITNOW";
    }

    @Override
    protected List<FetchedAd> download() {
        List<FetchedAd> ads = new ArrayList<>();
        for (int page = 1; page <= PAGES; page++) {
            JsonNode root = http.get().uri(URL, page).retrieve().body(JsonNode.class);
            if (root == null || !root.has("data")) break;
            for (JsonNode j : root.get("data")) {
                List<String> tags = new ArrayList<>();
                j.path("tags").forEach(t -> tags.add(t.asText()));
                List<String> types = new ArrayList<>();
                j.path("job_types").forEach(t -> types.add(t.asText()));
                boolean remote = j.path("remote").asBoolean(false);
                ads.add(new FetchedAd(
                        j.path("slug").asText(),
                        j.path("url").asText(),
                        j.path("title").asText(),
                        blankToNull(j.path("company_name").asText(null)),
                        blankToNull(j.path("location").asText(null)),
                        TextUtils.htmlToText(j.path("description").asText("")),
                        remote,
                        null,
                        types.isEmpty() ? null : String.join(", ", types),
                        contract(types),
                        country(j.path("location").asText(""), remote),
                        tags,
                        j.has("created_at") ? TextUtils.fromEpochSeconds(j.get("created_at").asLong()) : null));
            }
            if (root.path("links").path("next").isNull()) break;
            sleepQuietly(1000); // una richiesta al secondo verso la fonte
        }
        return ads;
    }

    /** Paese citato nella località; altrimenti Germania per gli annunci in sede (job board tedesco). */
    private static String country(String location, boolean remote) {
        String detected = CountryNames.detect(location);
        if (detected != null) return detected;
        return remote ? null : "DE";
    }

    private static AdContract contract(List<String> types) {
        String all = String.join(" ", types).toLowerCase(Locale.ROOT);
        if (all.contains("internship") || all.contains("praktikum")) return AdContract.INTERNSHIP;
        if (all.contains("freelance")) return AdContract.FREELANCE;
        if (all.contains("permanent") || all.contains("unbefristet")) return AdContract.PERMANENT;
        if (all.contains("part time") || all.contains("part-time") || all.contains("teilzeit")) return AdContract.PART_TIME;
        if (all.contains("full time") || all.contains("full-time") || all.contains("vollzeit")) return AdContract.FULL_TIME;
        return null;
    }

    private static void sleepQuietly(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
