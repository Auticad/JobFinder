package com.jobfinder.engine.site;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jobfinder.engine.connector.AdContract;
import com.jobfinder.engine.connector.ConnectorException;
import com.jobfinder.engine.connector.FetchedAd;
import com.jobfinder.engine.connector.RobotQuery;
import com.jobfinder.engine.connector.RobotQueryConnector;
import com.jobfinder.engine.connector.TextUtils;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Subito.it, in due modi:
 * <ul>
 *   <li>come <b>fonte</b> del robot: costruisce la ricerca nella categoria Lavoro con le parole chiave in
 *       {@code q} e la zona nel percorso, es.
 *       https://www.subito.it/annunci-lazio/vendita/offerte-lavoro/roma/?q=java+developer
 *       (sottocategoria "Offerte di lavoro": solo offerte, niente "cerco lavoro")
 *       (senza regione: annunci-italia);</li>
 *   <li>come <b>sito da monitorare</b>: legge l'indirizzo di una ricerca già filtrata incollato dall'utente.</li>
 * </ul>
 * Si leggono al massimo {@code app.subito.max-pages} pagine di risultati (5), fermandosi prima
 * se i risultati finiscono.
 *
 * <p>Il robots.txt di Subito vieta l'accesso automatico senza il loro permesso: questo lettore va usato
 * solo con l'autorizzazione di Subito; la fonte parte <b>spenta</b>. Per questo è prudente:
 * pagine limitate, cache di 30 minuti per ricerca, almeno 5 secondi tra due richieste, User-Agent che
 * dichiara il portale.
 *
 * <p>Si tengono solo le <b>offerte di lavoro</b>: la categoria contiene anche le inserzioni "cerco lavoro"
 * dei privati, che non sono annunci e contengono dati personali.
 */
@Component
@org.springframework.core.annotation.Order(0)
public class SubitoScraper implements SiteScraper, RobotQueryConnector {

    private static final String BASE = "https://www.subito.it/";

    private static final Logger log = LoggerFactory.getLogger(SubitoScraper.class);

    private static final String JOB_OFFERS_CATEGORY = "26"; // "Offerte di lavoro"
    private static final Duration CACHE_TTL = Duration.ofMinutes(30);
    private static final long MIN_INTERVAL_MS = 5_000;
    private static final ZoneId SUBITO_ZONE = ZoneId.of("Europe/Rome");
    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    private record CacheEntry(List<FetchedAd> ads, Instant at) {}

    /** Una pagina di risultati: offerte trovate e numero totale di pagine della ricerca. */
    record Page(List<FetchedAd> ads, int totalPages) {}

    private final RestClient http;
    private final ObjectMapper json;
    private final Map<String, CacheEntry> cache = new ConcurrentHashMap<>();
    private long lastRequestAt;

    private final int maxPages;

    public SubitoScraper(RestClient sourcesRestClient, ObjectMapper json,
                         @Value("${app.subito.max-pages:5}") int maxPages) {
        this.maxPages = Math.max(1, maxPages);
        this.http = sourcesRestClient;
        this.json = json;
    }

    @Override
    public String sourceCode() {
        return "SUBITO";
    }

    @Override
    public String code() {
        return sourceCode();
    }

    @Override
    public String skipReason(RobotQuery q) {
        if (q.countryCode() != null && !"IT".equals(q.countryCode())) return "Subito.it copre solo l'Italia";
        return null;
    }

    /**
     * Prova dalla zona più precisa alla più ampia: provincia, regione, tutta Italia. Si passa alla successiva
     * solo se Subito non riconosce l'indirizzo (404); la zona esatta la controlla poi il filtro del robot.
     */
    @Override
    public List<FetchedAd> search(RobotQuery q) {
        String region = slug(q.regionName());
        String province = slug(q.provinceName());
        List<String> areas = new ArrayList<>();
        if (region != null && province != null) areas.add("annunci-" + region + "/vendita/offerte-lavoro/" + province + "/");
        if (region != null) areas.add("annunci-" + region + "/vendita/offerte-lavoro/");
        areas.add("annunci-italia/vendita/offerte-lavoro/");
        for (String area : areas) {
            String url = UriComponentsBuilder.fromUriString(BASE + area)
                    .queryParam("q", q.keywords().trim())
                    .encode().build().toUriString();
            List<FetchedAd> ads = fetchIfExists(url);
            if (ads != null) return ads;
            log.info("Subito: zona non riconosciuta ({}), provo la successiva", url);
        }
        throw new ConnectorException("Subito non ha riconosciuto la ricerca");
    }

    /** "Valle d'Aosta" -> "valle-d-aosta", "Reggio nell'Emilia" -> "reggio-nell-emilia". */
    static String slug(String name) {
        if (name == null || name.isBlank()) return null;
        return TextUtils.normalize(name).replaceAll("[^a-z0-9]+", "-").replaceAll("^-+|-+$", "");
    }

    @Override
    public boolean supports(URI url) {
        String host = url.getHost();
        return host != null && (host.equalsIgnoreCase("subito.it") || host.toLowerCase(Locale.ROOT).endsWith(".subito.it"));
    }

    @Override
    public List<FetchedAd> fetch(String url) {
        List<FetchedAd> ads = fetchIfExists(firstPageUrl(url));
        if (ads == null) throw new ConnectorException("Pagina non trovata su Subito (404): controlla l'indirizzo");
        return ads;
    }

    /** Annunci della pagina (dalla cache se recente), oppure null se Subito risponde 404. */
    /**
     * Annunci della ricerca, dalla pagina 1 fino a maxPages (parametro "o"), dalla cache se recenti.
     * Restituisce null se Subito risponde 404 alla prima pagina.
     */
    private List<FetchedAd> fetchIfExists(String firstPage) {
        CacheEntry cached = cache.get(firstPage);
        if (cached != null && cached.at().plus(CACHE_TTL).isAfter(Instant.now())) {
            return cached.ads();
        }
        Map<String, FetchedAd> ads = new LinkedHashMap<>(); // per id: gli annunci in evidenza possono ripetersi
        int pagesRead = 0;
        for (int n = 1; n <= maxPages; n++) {
            String url = n == 1 ? firstPage
                    : UriComponentsBuilder.fromUriString(firstPage).replaceQueryParam("o", n).build().toUriString();
            String html = download(url);
            if (html == null) {
                if (n == 1) return null;
                break;
            }
            Page page = parse(html);
            pagesRead = n;
            page.ads().forEach(ad -> ads.putIfAbsent(ad.externalId(), ad));
            if (n >= page.totalPages()) break;
        }
        List<FetchedAd> result = List.copyOf(ads.values());
        cache.put(firstPage, new CacheEntry(result, Instant.now()));
        log.info("Subito: {} offerte lette da {} ({} pagine)", result.size(), firstPage, pagesRead);
        return result;
    }

    /** Controlla che sia una ricerca nella categoria Lavoro e toglie l'eventuale numero di pagina. */
    static String firstPageUrl(String url) {
        URI uri = URI.create(url.trim());
        String path = uri.getPath() == null ? "" : uri.getPath();
        if (!path.contains("/lavoro") && !path.contains("/offerte-lavoro")) {
            throw new ConnectorException("L'indirizzo di Subito deve essere una ricerca nella categoria Lavoro "
                    + "(es. https://www.subito.it/annunci-lombardia/vendita/offerte-lavoro/milano/?q=java)");
        }
        return UriComponentsBuilder.fromUri(uri).replaceQueryParam("o").fragment(null).build().toUriString();
    }

    /** Scarica la pagina rispettando l'intervallo minimo tra le richieste; null se 404. */
    private synchronized String download(String url) {
        long wait = lastRequestAt + MIN_INTERVAL_MS - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ConnectorException("Lettura interrotta", e);
            }
        }
        try {
            return http.get().uri(URI.create(url))
                    .header("Accept", "text/html")
                    .header("Accept-Language", "it-IT,it;q=0.9")
                    .retrieve()
                    .body(String.class);
        } catch (HttpClientErrorException.NotFound e) {
            return null;
        } catch (Exception e) {
            throw new ConnectorException("Subito non raggiungibile: " + e.getMessage(), e);
        } finally {
            lastRequestAt = System.currentTimeMillis();
        }
    }

    /** Gli annunci sono nel JSON che la pagina incorpora (__NEXT_DATA__), già strutturati. */
    Page parse(String html) {
        Element script = Jsoup.parse(html).selectFirst("script#__NEXT_DATA__");
        if (script == null) {
            throw new ConnectorException("Pagina di Subito in un formato non riconosciuto (dati degli annunci assenti)");
        }
        JsonNode items;
        try {
            items = json.readTree(script.data()).path("props").path("pageProps").path("initialState").path("items");
        } catch (Exception e) {
            throw new ConnectorException("Dati della pagina di Subito non leggibili", e);
        }
        if (items.path("hasError").asBoolean(false)) {
            throw new ConnectorException("Subito ha risposto con un errore alla ricerca");
        }
        List<FetchedAd> ads = new ArrayList<>();
        for (JsonNode j : items.path("originalList")) {
            if (!"AdItem".equals(j.path("kind").asText())) continue;
            if (!JOB_OFFERS_CATEGORY.equals(j.path("category").path("id").asText())) continue;
            String url = j.path("urls").path("default").asText(null);
            String title = j.path("subject").asText(null);
            if (url == null || title == null) continue;

            JsonNode f = j.path("features");
            String contractType = feature(f, "/contract_type");
            String workHour = feature(f, "/work_hour");
            String contractText = joinNonBlank(contractType, workHour);
            String body = j.path("body").asText("");
            List<String> tags = new ArrayList<>();
            Optional.ofNullable(feature(f, "/job_category")).ifPresent(tags::add);
            Optional.ofNullable(feature(f, "/work_level")).ifPresent(tags::add);

            ads.add(new FetchedAd(
                    externalId(j, url),
                    url,
                    title.trim(),
                    company(j.path("advertiser")),
                    location(j.path("geo")),
                    body,
                    isRemote(title + " " + body),
                    feature(f, "/salary") != null ? feature(f, "/salary") : feature(f, "/price"),
                    contractText,
                    contract(contractText),
                    "IT",
                    tags,
                    date(j.path("date").asText(null))));
        }
        return new Page(ads, items.path("totalPages").asInt(1));
    }

    /** L'urn termina con l'id numerico dell'annuncio (lo stesso che compare nell'indirizzo). */
    private static String externalId(JsonNode j, String url) {
        String urn = j.path("urn").asText("");
        int i = urn.lastIndexOf(':');
        return i >= 0 && i < urn.length() - 1 ? urn.substring(i + 1) : url;
    }

    private static String feature(JsonNode features, String key) {
        JsonNode values = features.path(key).path("values");
        if (!values.isArray() || values.isEmpty()) return null;
        String v = values.get(0).path("value").asText(null);
        return v == null || v.isBlank() ? null : v.trim();
    }

    private static String company(JsonNode advertiser) {
        if (!advertiser.path("company").asBoolean(false)) return null;
        String name = advertiser.path("name").asText("");
        return name.isBlank() ? null : name.trim();
    }

    /** Es. "Milano (MI), Lombardia". */
    private static String location(JsonNode geo) {
        String town = geo.path("town").path("value").asText("");
        String province = geo.path("city").path("shortName").asText("");
        String region = geo.path("region").path("value").asText("");
        StringBuilder sb = new StringBuilder(town);
        if (!province.isBlank()) sb.append(sb.isEmpty() ? "" : " ").append("(").append(province).append(")");
        if (!region.isBlank()) sb.append(sb.isEmpty() ? "" : ", ").append(region);
        return sb.isEmpty() ? null : sb.toString();
    }

    private static boolean isRemote(String text) {
        String t = TextUtils.normalize(text);
        return t.contains("full remote") || t.contains("da remoto") || t.contains("100% remote")
                || t.contains("lavoro remoto") || t.contains("in remoto");
    }

    private static AdContract contract(String text) {
        if (text == null) return null;
        String t = TextUtils.normalize(text);
        if (t.contains("stage") || t.contains("tirocinio")) return AdContract.INTERNSHIP;
        if (t.contains("partita iva") || t.contains("collaborazione") || t.contains("freelance")) return AdContract.FREELANCE;
        if (t.contains("indeterminato")) return AdContract.PERMANENT;
        if (t.contains("part time") || t.contains("part-time")) return AdContract.PART_TIME;
        if (t.contains("full time") || t.contains("full-time")) return AdContract.FULL_TIME;
        return null;
    }

    /** Le date di Subito sono nell'ora italiana; il portale le salva in UTC come le altre fonti. */
    private static LocalDateTime date(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return LocalDateTime.parse(s, DATE).atZone(SUBITO_ZONE).withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (Exception e) {
            return null;
        }
    }

    private static String joinNonBlank(String a, String b) {
        if (a == null) return b;
        if (b == null) return a;
        return a + ", " + b;
    }
}
