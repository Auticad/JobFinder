package com.jobfinder.engine.connector;

import tools.jackson.databind.JsonNode;
import com.jobfinder.settings.SettingsService;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.text.NumberFormat;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Adzuna (https://developer.adzuna.com): aggregatore con API a chiave (app_id + app_key, nelle Impostazioni).
 * Cerca con le parole chiave del robot e la sua zona: 2 pagine da 50 annunci, ultimi 30 giorni, più recenti
 * prima. Cache di 1 ora per ricerca. La descrizione restituita è un estratto: l'annuncio completo è sul link.
 * Condizioni d'uso: gli annunci mostrati vanno attribuiti ad Adzuna con un link (la scheda annuncio lo fa).
 */
@Component
public class AdzunaConnector implements RobotQueryConnector {

    private static final String URL = "https://api.adzuna.com/v1/api/jobs/{country}/search/{page}";
    private static final int PAGES = 2;
    private static final int PER_PAGE = 50;
    private static final int MAX_DAYS_OLD = 30;

    /** Paesi in cui Adzuna pubblica annunci (codici minuscoli usati nell'URL). */
    static final Set<String> COUNTRIES = Set.of(
            "gb", "us", "at", "au", "be", "br", "ca", "ch", "de", "es", "fr", "in", "it", "mx", "nl", "nz", "pl", "sg", "za");

    private final RestClient http;
    private final SettingsService settings;
    private final QueryCache cache = new QueryCache(Duration.ofHours(1));

    public AdzunaConnector(RestClient sourcesRestClient, SettingsService settings) {
        this.http = sourcesRestClient;
        this.settings = settings;
    }

    @Override
    public String code() {
        return "ADZUNA";
    }

    @Override
    public String skipReason(RobotQuery q) {
        if (!settings.isSet(SettingsService.ADZUNA_APP_ID) || !settings.isSet(SettingsService.ADZUNA_APP_KEY)) {
            return "Chiavi Adzuna non configurate (Impostazioni → Fonti)";
        }
        if (!COUNTRIES.contains(country(q))) return "Adzuna non copre questo paese";
        return null;
    }

    @Override
    public List<FetchedAd> search(RobotQuery q) {
        String key = String.join("|", country(q), q.keywords().trim().toLowerCase(Locale.ROOT),
                String.valueOf(q.regionName()), String.valueOf(q.provinceName()));
        return cache.get(key, () -> download(q, PAGES));
    }

    @Override
    public List<FetchedAd> test() {
        return download(new RobotQuery("developer", "IT", null, null), 1);
    }

    /** Senza paese si cerca in Italia, il mercato principale del portale. */
    private static String country(RobotQuery q) {
        return q.countryCode() == null ? "it" : q.countryCode().toLowerCase(Locale.ROOT);
    }

    private List<FetchedAd> download(RobotQuery q, int pages) {
        String appId = settings.get(SettingsService.ADZUNA_APP_ID)
                .orElseThrow(() -> new ConnectorException("App ID di Adzuna non configurato"));
        String appKey = settings.get(SettingsService.ADZUNA_APP_KEY)
                .orElseThrow(() -> new ConnectorException("App Key di Adzuna non configurata"));
        String country = country(q);
        List<FetchedAd> ads = new ArrayList<>();
        for (int page = 1; page <= pages; page++) {
            UriComponentsBuilder uri = UriComponentsBuilder.fromUriString(URL)
                    .queryParam("app_id", appId)
                    .queryParam("app_key", appKey)
                    .queryParam("results_per_page", PER_PAGE)
                    .queryParam("what", q.keywords().trim())
                    .queryParam("max_days_old", MAX_DAYS_OLD)
                    .queryParam("sort_by", "date")
                    .queryParam("content-type", "application/json");
            // Zona: provincia come centro della ricerca (30 km), altrimenti la regione come area
            if (q.provinceName() != null) {
                uri.queryParam("where", q.provinceName()).queryParam("distance", 30);
            } else if (q.regionName() != null) {
                uri.queryParam("location1", q.regionName());
            }
            JsonNode root;
            try {
                root = http.get().uri(uri.encode().buildAndExpand(country, page).toUri()).retrieve().body(JsonNode.class);
            } catch (HttpClientErrorException.Unauthorized | HttpClientErrorException.Forbidden e) {
                throw new ConnectorException("Adzuna ha rifiutato le chiavi: controlla App ID e App Key", e);
            } catch (HttpClientErrorException.TooManyRequests e) {
                throw new ConnectorException("Adzuna: limite di richieste raggiunto, riprova più tardi", e);
            } catch (Exception e) {
                throw new ConnectorException("Adzuna non raggiungibile: " + e.getMessage(), e);
            }
            JsonNode results = root == null ? null : root.path("results");
            if (results == null || !results.isArray() || results.isEmpty()) break;
            for (JsonNode j : results) ads.add(toAd(j, country));
            if (results.size() < PER_PAGE) break;
        }
        return ads;
    }

    private static FetchedAd toAd(JsonNode j, String country) {
        String title = TextUtils.htmlToText(j.path("title").asText(""));
        String description = TextUtils.htmlToText(j.path("description").asText(""));
        String contractType = j.path("contract_type").asText(null);
        String contractTime = j.path("contract_time").asText(null);
        List<String> tags = new ArrayList<>();
        String category = j.path("category").path("label").asText(null);
        if (category != null) tags.add(category);
        return new FetchedAd(
                j.path("id").asText(),
                j.path("redirect_url").asText(),
                title,
                blankToNull(j.path("company").path("display_name").asText(null)),
                blankToNull(j.path("location").path("display_name").asText(null)),
                description,
                TextUtils.looksRemote(title + " " + description),
                salary(j),
                contractText(contractType, contractTime),
                contract(contractType, contractTime),
                country.toUpperCase(Locale.ROOT),
                tags,
                date(j.path("created").asText(null)));
    }

    /** Solo lo stipendio indicato nell'annuncio, non quello stimato da Adzuna. */
    private static String salary(JsonNode j) {
        if (j.path("salary_is_predicted").asInt(0) == 1) return null;
        double min = j.path("salary_min").asDouble(0), max = j.path("salary_max").asDouble(0);
        if (min <= 0 && max <= 0) return null;
        NumberFormat nf = NumberFormat.getIntegerInstance(Locale.ITALY);
        if (min > 0 && max > 0 && min != max) return nf.format(min) + " - " + nf.format(max);
        return nf.format(Math.max(min, max));
    }

    private static String contractText(String type, String time) {
        List<String> parts = new ArrayList<>();
        if ("permanent".equals(type)) parts.add("Tempo indeterminato");
        if ("contract".equals(type)) parts.add("A progetto / a termine");
        if ("full_time".equals(time)) parts.add("Full time");
        if ("part_time".equals(time)) parts.add("Part time");
        return parts.isEmpty() ? null : String.join(", ", parts);
    }

    private static AdContract contract(String type, String time) {
        if ("permanent".equals(type)) return AdContract.PERMANENT;
        if ("part_time".equals(time)) return AdContract.PART_TIME;
        if ("full_time".equals(time)) return AdContract.FULL_TIME;
        return null;
    }

    private static LocalDateTime date(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return OffsetDateTime.parse(s).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (Exception e) {
            return null;
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
