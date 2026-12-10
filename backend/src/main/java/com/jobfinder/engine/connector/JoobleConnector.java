package com.jobfinder.engine.connector;

import tools.jackson.databind.JsonNode;
import com.jobfinder.settings.SettingsService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.time.Duration;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;

/**
 * Jooble (https://it.jooble.org/api/about): aggregatore con chiave API per paese (quella italiana si chiede
 * su it.jooble.org). Una richiesta POST per ricerca, 50 annunci, cache di 3 ore.
 * Il piano gratuito concede 100 richieste al giorno (azzerate a mezzanotte UTC): il connettore le conta
 * e si ferma a {@value #DAILY_BUDGET} per lasciare margine alle prove.
 */
@Component
public class JoobleConnector implements RobotQueryConnector {

    private static final Logger log = LoggerFactory.getLogger(JoobleConnector.class);
    private static final List<String> HOSTS = List.of("https://it.jooble.org/api/", "https://jooble.org/api/");
    static final int DAILY_BUDGET = 90;
    private static final int PER_PAGE = 50;

    private final RestClient http;
    private final SettingsService settings;
    private final QueryCache cache = new QueryCache(Duration.ofHours(3));
    /** Contatore giornaliero salvato nelle impostazioni ("AAAA-MM-GG:n"), così resiste ai riavvii. */
    private static final String USAGE_KEY = "source.JOOBLE.usage";
    /** Host che ha accettato la chiave l'ultima volta. */
    private volatile String workingHost;
    private volatile String workingHostForKey;

    public JoobleConnector(RestClient sourcesRestClient, SettingsService settings) {
        this.http = sourcesRestClient;
        this.settings = settings;
    }

    @Override
    public String code() {
        return "JOOBLE";
    }

    @Override
    public String skipReason(RobotQuery q) {
        if (!settings.isSet(SettingsService.JOOBLE_API_KEY)) return "Chiave Jooble non configurata (Impostazioni → Fonti)";
        if (q.countryCode() != null && !"IT".equals(q.countryCode())) {
            return "La chiave Jooble configurata è per l'Italia (it.jooble.org)";
        }
        return null;
    }

    @Override
    public List<FetchedAd> search(RobotQuery q) {
        String location = location(q);
        String key = q.keywords().trim().toLowerCase(Locale.ROOT) + "|" + location.toLowerCase(Locale.ROOT);
        return cache.get(key, () -> download(q.keywords().trim(), location));
    }

    @Override
    public List<FetchedAd> test() {
        return download("developer", "Italia");
    }

    /** Richieste usate oggi (UTC), per le Impostazioni. */
    public synchronized int usedToday() {
        String today = LocalDate.now(ZoneOffset.UTC).toString();
        return settings.get(USAGE_KEY)
                .filter(v -> v.startsWith(today + ":"))
                .map(v -> {
                    try {
                        return Integer.parseInt(v.substring(today.length() + 1));
                    } catch (NumberFormatException e) {
                        return 0;
                    }
                })
                .orElse(0);
    }

    private static String location(RobotQuery q) {
        if (q.provinceName() != null) return q.provinceName();
        if (q.regionName() != null) return q.regionName();
        return "Italia";
    }

    private List<FetchedAd> download(String keywords, String location) {
        String apiKey = settings.get(SettingsService.JOOBLE_API_KEY)
                .orElseThrow(() -> new ConnectorException("Chiave Jooble non configurata"));
        Map<String, Object> body = Map.of("keywords", keywords, "location", location, "page", 1, "ResultOnPage", PER_PAGE);

        List<String> hosts = new ArrayList<>(HOSTS);
        if (workingHost != null && apiKey.equals(workingHostForKey)) {
            hosts.remove(workingHost);
            hosts.add(0, workingHost);
        }
        HttpClientErrorException.Forbidden lastForbidden = null;
        for (String host : hosts) {
            reserveRequest();
            try {
                JsonNode root = http.post().uri(host + "{key}", apiKey)
                        .header("Content-Type", "application/json")
                        .body(body)
                        .retrieve().body(JsonNode.class);
                workingHost = host;
                workingHostForKey = apiKey;
                List<FetchedAd> ads = new ArrayList<>();
                if (root != null) root.path("jobs").forEach(j -> ads.add(toAd(j)));
                log.info("Jooble: {} annunci per \"{}\" a {} ({} richieste oggi)", ads.size(), keywords, location, usedToday());
                return ads;
            } catch (HttpClientErrorException.Forbidden e) {
                lastForbidden = e; // chiave non valida per questo host: si prova il successivo
            } catch (HttpClientErrorException.TooManyRequests e) {
                throw new ConnectorException("Jooble: limite giornaliero di richieste raggiunto, riprova domani", e);
            } catch (Exception e) {
                throw new ConnectorException("Jooble non raggiungibile: " + e.getMessage(), e);
            }
        }
        throw new ConnectorException("Jooble ha rifiutato la chiave: controlla che sia quella di it.jooble.org", lastForbidden);
    }

    private synchronized void reserveRequest() {
        int used = usedToday();
        if (used >= DAILY_BUDGET) {
            throw new ConnectorException("Jooble: raggiunte le " + DAILY_BUDGET
                    + " richieste di oggi (il piano gratuito ne concede 100), riprova domani");
        }
        settings.set(USAGE_KEY, LocalDate.now(ZoneOffset.UTC) + ":" + (used + 1), false, "system");
    }

    private static FetchedAd toAd(JsonNode j) {
        String title = TextUtils.htmlToText(j.path("title").asText(""));
        String snippet = TextUtils.htmlToText(j.path("snippet").asText(""));
        String type = blankToNull(j.path("type").asText(null));
        return new FetchedAd(
                j.path("id").asText(),
                j.path("link").asText(),
                title,
                blankToNull(j.path("company").asText(null)),
                blankToNull(j.path("location").asText(null)),
                snippet,
                TextUtils.looksRemote(title + " " + snippet),
                blankToNull(j.path("salary").asText(null)),
                type,
                contract(type),
                "IT",
                List.of(),
                date(j.path("updated").asText(null)));
    }

    private static AdContract contract(String type) {
        if (type == null) return null;
        String t = TextUtils.normalize(type);
        if (t.contains("intern") || t.contains("stage") || t.contains("tirocinio")) return AdContract.INTERNSHIP;
        if (t.contains("freelance") || t.contains("partita iva")) return AdContract.FREELANCE;
        if (t.contains("indeterminato") || t.contains("permanent")) return AdContract.PERMANENT;
        if (t.contains("part")) return AdContract.PART_TIME;
        if (t.contains("full") || t.contains("tempo pieno")) return AdContract.FULL_TIME;
        return null;
    }

    /** Es. "2023-09-15T12:55:35.3870000" (senza fuso): si tiene fino ai secondi. */
    private static LocalDateTime date(String s) {
        if (s == null || s.length() < 19) return null;
        try {
            return LocalDateTime.parse(s.substring(0, 19));
        } catch (Exception e) {
            return null;
        }
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
