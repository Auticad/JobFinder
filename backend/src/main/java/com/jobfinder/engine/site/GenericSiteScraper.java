package com.jobfinder.engine.site;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jobfinder.engine.connector.*;
import org.jsoup.Jsoup;
import org.jsoup.nodes.Document;
import org.jsoup.nodes.Element;
import org.jsoup.parser.Parser;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import com.jobfinder.engine.EngineConfig;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Lettore generico dei "Siti da monitorare" (pagine "Lavora con noi", portali di settore).
 * Funziona con i siti che pubblicano dati strutturati, senza bisogno di un lettore dedicato:
 * <ol>
 *   <li>feed RSS/Atom di offerte;</li>
 *   <li>dati JSON-LD schema.org {@code JobPosting} (quelli che i siti pubblicano per Google Jobs), anche dentro
 *       {@code @graph} o {@code ItemList};</li>
 *   <li>se la pagina elenca solo i link alle offerte ({@code ItemList} con url), legge fino a
 *       {@value #MAX_DETAIL_PAGES} pagine di dettaglio dello stesso sito.</li>
 * </ol>
 * Prima di ogni pagina controlla il robots.txt; tra due richieste allo stesso sito attende 2 secondi;
 * cache di 1 ora per indirizzo. Viene provato per ultimo, dopo i lettori dedicati (es. Subito).
 */
@Component
@Order(Ordered.LOWEST_PRECEDENCE)
public class GenericSiteScraper implements SiteScraper {

    private static final Logger log = LoggerFactory.getLogger(GenericSiteScraper.class);
    static final int MAX_DETAIL_PAGES = 15;
    private static final long PER_HOST_INTERVAL_MS = 2_000;

    private final RestClient http;
    private final ObjectMapper json;
    private final RobotsTxt robotsTxt;
    private final QueryCache cache = new QueryCache(Duration.ofHours(1));
    private final Map<String, Long> lastRequestByHost = new ConcurrentHashMap<>();

    private static final int MAX_REDIRECTS = 5;

    public GenericSiteScraper(ObjectMapper json, RobotsTxt robotsTxt) {
        // I reindirizzamenti si seguono a mano, per controllare il robots.txt anche della pagina di arrivo
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER)
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().requestFactory(factory)
                .defaultHeader("User-Agent", EngineConfig.USER_AGENT).build();
        this.json = json;
        this.robotsTxt = robotsTxt;
    }

    @Override
    public String sourceCode() {
        return "SITE";
    }

    @Override
    public boolean supports(URI url) {
        String scheme = url.getScheme();
        return url.getHost() != null && ("http".equalsIgnoreCase(scheme) || "https".equalsIgnoreCase(scheme));
    }

    @Override
    public List<FetchedAd> fetch(String url) {
        return cache.get(url.trim(), () -> read(URI.create(url.trim())));
    }

    private List<FetchedAd> read(URI url) {
        String body = download(url);
        String head = body.stripLeading().substring(0, Math.min(400, body.stripLeading().length())).toLowerCase(Locale.ROOT);
        if (head.startsWith("<?xml") || head.contains("<rss") || head.contains("<feed")) {
            List<FetchedAd> ads = parseFeed(body, url);
            if (!ads.isEmpty()) return ads;
        }

        Document doc = Jsoup.parse(body, url.toString());
        Map<String, FetchedAd> ads = new LinkedHashMap<>();
        Set<String> detailLinks = new LinkedHashSet<>();
        collectJsonLd(doc, url, ads, detailLinks);
        if (ads.isEmpty() && detailLinks.isEmpty()) detailLinks.addAll(offerLinks(doc, url));

        if (ads.isEmpty() && !detailLinks.isEmpty()) {
            int read = 0;
            for (String link : detailLinks) {
                if (read >= MAX_DETAIL_PAGES) break;
                URI detail = URI.create(link);
                if (!url.getHost().equalsIgnoreCase(detail.getHost()) || !robotsTxt.isAllowed(detail)) continue;
                try {
                    Document d = Jsoup.parse(download(detail), link);
                    collectJsonLd(d, detail, ads, new LinkedHashSet<>());
                    read++;
                } catch (Exception e) {
                    log.debug("Dettaglio {} non leggibile: {}", link, e.getMessage());
                }
            }
        }

        if (ads.isEmpty()) {
            Element feed = doc.selectFirst("link[rel=alternate][type~=(rss|atom)]");
            String hint = feed != null ? " Il sito ha un feed: prova a inserire " + feed.absUrl("href") : "";
            throw new ConnectorException("Nessun annuncio riconosciuto: la pagina non pubblica offerte in formato "
                    + "strutturato (JobPosting) né come feed RSS. Serve un lettore dedicato per questo sito." + hint);
        }
        log.info("Sito {}: {} annunci letti", url.getHost(), ads.size());
        return List.copyOf(ads.values());
    }

    /**
     * Link alle singole offerte in una pagina elenco senza dati strutturati: stesso sito, sotto la stessa
     * sezione dell'indirizzo (es. /offerte-lavoro/...), più profondi della pagina e con un ultimo tratto lungo
     * (le pagine di dettaglio hanno di solito titolo e codice nell'indirizzo).
     */
    private static final java.util.regex.Pattern ID_IN_PATH = java.util.regex.Pattern.compile(
            "\\d{5,}|[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}|[0-9a-f]{12,}", java.util.regex.Pattern.CASE_INSENSITIVE);

    private static String lastSegment(String url) {
        String[] parts = Arrays.stream(url.split("/")).filter(x -> !x.isEmpty()).toArray(String[]::new);
        return parts.length == 0 ? "" : parts[parts.length - 1];
    }

    static List<String> offerLinks(Document doc, URI page) {
        String path = page.getPath() == null ? "/" : page.getPath();
        String[] segments = path.split("/");
        String section = segments.length > 1 ? "/" + segments[1] + "/" : "/";
        int depth = (int) Arrays.stream(segments).filter(x -> !x.isEmpty()).count();
        Set<String> links = new LinkedHashSet<>();
        for (Element a : doc.select("a[href]")) {
            String abs = a.absUrl("href");
            if (abs.isBlank()) continue;
            URI u;
            try {
                u = URI.create(abs);
            } catch (IllegalArgumentException e) {
                continue;
            }
            String p = u.getPath();
            if (u.getHost() == null || !u.getHost().equalsIgnoreCase(page.getHost()) || p == null) continue;
            if (u.getQuery() != null || !p.startsWith(section) || p.equals(path)) continue;
            String[] parts = Arrays.stream(p.split("/")).filter(x -> !x.isEmpty()).toArray(String[]::new);
            if (parts.length <= Math.max(depth, 1) - (section.equals("/") ? 0 : 1) || parts[parts.length - 1].length() < 20) continue;
            links.add(u.getScheme() + "://" + u.getRawAuthority() + p);
        }
        // Se ci sono link con un codice (numero lungo, UUID, esadecimale) si tengono solo quelli:
        // sono le pagine delle singole offerte, gli altri di solito sono categorie o filtri
        List<String> withId = links.stream().filter(l -> ID_IN_PATH.matcher(lastSegment(l)).find()).toList();
        return withId.isEmpty() ? new ArrayList<>(links) : withId;
    }

    /** Scarica la pagina seguendo i reindirizzamenti; ogni indirizzo deve essere permesso dal robots.txt. */
    private String download(URI start) {
        URI url = start;
        for (int hop = 0; hop <= MAX_REDIRECTS; hop++) {
            var response = fetchOnce(url);
            int status = response.getStatusCode().value();
            if (status >= 300 && status < 400 && response.getHeaders().getLocation() != null) {
                url = url.resolve(response.getHeaders().getLocation());
                continue;
            }
            if (status >= 400) throw new ConnectorException("Pagina non raggiungibile (errore " + status + ")");
            String body = response.getBody();
            if (body == null || body.isBlank()) throw new ConnectorException("La pagina è vuota");
            return body;
        }
        throw new ConnectorException("Troppi reindirizzamenti");
    }

    /** Una richiesta, se il robots.txt lo permette, rispettando l'intervallo per sito. */
    private org.springframework.http.ResponseEntity<String> fetchOnce(URI url) {
        if (!robotsTxt.isAllowed(url)) {
            throw new SiteNotAllowedException("Il sito non consente la lettura automatica di questa pagina (robots.txt)");
        }
        String host = url.getHost().toLowerCase(Locale.ROOT);
        synchronized (this) {
            long wait = lastRequestByHost.getOrDefault(host, 0L) + PER_HOST_INTERVAL_MS - System.currentTimeMillis();
            if (wait > 0) {
                try {
                    Thread.sleep(wait);
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new ConnectorException("Lettura interrotta", e);
                }
            }
            lastRequestByHost.put(host, System.currentTimeMillis());
        }
        try {
            return http.get().uri(url)
                    .header("Accept", "text/html,application/xhtml+xml,application/rss+xml,application/xml;q=0.9,*/*;q=0.8")
                    .header("Accept-Language", "it-IT,it;q=0.9,en;q=0.5")
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {})
                    .toEntity(String.class);
        } catch (Exception e) {
            throw new ConnectorException("Pagina non raggiungibile: " + e.getMessage(), e);
        }
    }

    // ---------- JSON-LD ----------

    private void collectJsonLd(Document doc, URI pageUrl, Map<String, FetchedAd> ads, Set<String> detailLinks) {
        for (Element script : doc.select("script[type=application/ld+json]")) {
            try {
                visit(json.readTree(script.data()), pageUrl, ads, detailLinks);
            } catch (Exception e) {
                log.debug("JSON-LD non valido su {}: {}", pageUrl, e.getMessage());
            }
        }
    }

    private void visit(JsonNode node, URI pageUrl, Map<String, FetchedAd> ads, Set<String> detailLinks) {
        if (node == null) return;
        if (node.isArray()) {
            node.forEach(n -> visit(n, pageUrl, ads, detailLinks));
            return;
        }
        if (!node.isObject()) return;
        if (hasType(node, "JobPosting")) {
            FetchedAd ad = toAd(node, pageUrl);
            if (ad != null) ads.putIfAbsent(ad.externalId(), ad);
            return;
        }
        if (node.has("@graph")) visit(node.get("@graph"), pageUrl, ads, detailLinks);
        if (hasType(node, "ItemList")) {
            for (JsonNode el : node.path("itemListElement")) {
                JsonNode item = el.has("item") ? el.get("item") : el;
                if (item.isObject() && hasType(item, "JobPosting")) {
                    visit(item, pageUrl, ads, detailLinks);
                } else {
                    String link = item.isTextual() ? item.asText() : item.path("url").asText(el.path("url").asText(null));
                    if (link != null && !link.isBlank()) detailLinks.add(pageUrl.resolve(link.trim()).toString());
                }
            }
        }
    }

    private static boolean hasType(JsonNode node, String type) {
        JsonNode t = node.get("@type");
        if (t == null) return false;
        if (t.isArray()) {
            for (JsonNode x : t) if (type.equalsIgnoreCase(x.asText())) return true;
            return false;
        }
        return type.equalsIgnoreCase(t.asText());
    }

    private FetchedAd toAd(JsonNode j, URI pageUrl) {
        String title = TextUtils.htmlToText(j.path("title").asText(j.path("name").asText("")));
        if (title.isBlank()) return null;
        String url = j.path("url").asText(null);
        url = url == null || url.isBlank() ? pageUrl.toString() : pageUrl.resolve(url.trim()).toString();
        String description = TextUtils.htmlToText(j.path("description").asText(""));
        String id = identifier(j.get("identifier"));
        String externalId = id != null ? id + "@" + pageUrl.getHost() : url;

        List<String> places = new ArrayList<>();
        String country = null;
        JsonNode locations = j.path("jobLocation");
        for (JsonNode loc : locations.isArray() ? locations : List.of(locations)) {
            JsonNode a = loc.path("address");
            String place = joinNonBlank(", ", a.path("addressLocality").asText(null), a.path("addressRegion").asText(null));
            if (place != null && !places.contains(place)) places.add(place);
            if (country == null) country = countryCode(a.path("addressCountry"));
        }
        boolean remote = "TELECOMMUTE".equalsIgnoreCase(j.path("jobLocationType").asText(""))
                || TextUtils.looksRemote(title + " " + description);
        String employment = employmentType(j.get("employmentType"));
        return new FetchedAd(
                TextUtils.truncate(externalId, 255),
                url,
                title,
                orgName(j.get("hiringOrganization")),
                places.isEmpty() ? null : String.join(" / ", places),
                description,
                remote,
                salary(j.path("baseSalary")),
                employment,
                contract(employment),
                country,
                List.of(),
                date(j.path("datePosted").asText(null)));
    }

    private static String identifier(JsonNode id) {
        if (id == null || id.isNull()) return null;
        if (id.isTextual() || id.isNumber()) return id.asText();
        String v = id.path("value").asText(null);
        return v == null || v.isBlank() ? null : v;
    }

    private static String orgName(JsonNode org) {
        if (org == null || org.isNull()) return null;
        String name = org.isTextual() ? org.asText() : org.path("name").asText(null);
        return name == null || name.isBlank() ? null : name.trim();
    }

    private static String countryCode(JsonNode c) {
        if (c == null || c.isMissingNode() || c.isNull()) return null;
        String v = c.isTextual() ? c.asText() : c.path("name").asText("");
        v = v.trim();
        if (v.length() == 2) return v.toUpperCase(Locale.ROOT);
        return CountryNames.detect(v);
    }

    private static String employmentType(JsonNode t) {
        if (t == null || t.isNull()) return null;
        List<String> values = new ArrayList<>();
        if (t.isArray()) t.forEach(x -> values.add(x.asText())); else values.add(t.asText());
        List<String> labels = values.stream().map(v -> switch (v.toUpperCase(Locale.ROOT)) {
            case "FULL_TIME" -> "Full time";
            case "PART_TIME" -> "Part time";
            case "CONTRACTOR" -> "Collaborazione / freelance";
            case "TEMPORARY" -> "Tempo determinato";
            case "INTERN" -> "Stage";
            case "PER_DIEM" -> "A giornata";
            default -> v;
        }).filter(v -> !v.isBlank()).toList();
        return labels.isEmpty() ? null : String.join(", ", labels);
    }

    private static AdContract contract(String text) {
        if (text == null) return null;
        String t = TextUtils.normalize(text);
        if (t.contains("stage")) return AdContract.INTERNSHIP;
        if (t.contains("freelance")) return AdContract.FREELANCE;
        if (t.contains("part time")) return AdContract.PART_TIME;
        if (t.contains("full time")) return AdContract.FULL_TIME;
        return null;
    }

    private static String salary(JsonNode s) {
        if (s == null || s.isMissingNode() || s.isNull()) return null;
        if (s.isNumber() || s.isTextual()) return s.asText();
        String currency = s.path("currency").asText("");
        JsonNode v = s.path("value");
        String amount;
        if (v.isObject()) {
            String min = v.path("minValue").asText(""), max = v.path("maxValue").asText(""), one = v.path("value").asText("");
            amount = !min.isBlank() && !max.isBlank() ? min + " - " + max : !one.isBlank() ? one : (min + max);
            String unit = v.path("unitText").asText("");
            if (!unit.isBlank()) amount += " " + switch (unit.toUpperCase(Locale.ROOT)) {
                case "HOUR" -> "all'ora";
                case "DAY" -> "al giorno";
                case "WEEK" -> "a settimana";
                case "MONTH" -> "al mese";
                case "YEAR" -> "all'anno";
                default -> "/ " + unit.toLowerCase(Locale.ROOT);
            };
        } else {
            amount = v.asText("");
        }
        if (amount.isBlank()) return null;
        String cur = "EUR".equalsIgnoreCase(currency) ? "€" : currency;
        return (cur + " " + amount).trim();
    }

    private static LocalDateTime date(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return OffsetDateTime.parse(s).withOffsetSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (Exception ignored) {
        }
        try {
            return LocalDateTime.parse(s);
        } catch (Exception ignored) {
        }
        try {
            return LocalDate.parse(s.substring(0, Math.min(10, s.length()))).atStartOfDay();
        } catch (Exception e) {
            return null;
        }
    }

    // ---------- RSS / Atom ----------

    private List<FetchedAd> parseFeed(String xml, URI feedUrl) {
        Document d = Jsoup.parse(xml, feedUrl.toString(), Parser.xmlParser());
        List<FetchedAd> ads = new ArrayList<>();
        for (Element item : d.select("item, entry")) {
            String title = TextUtils.htmlToText(text(item, "title"));
            String link = text(item, "link");
            if (link.isBlank()) {
                Element l = item.selectFirst("link[href]");
                link = l != null ? l.attr("href") : "";
            }
            if (title.isBlank() || link.isBlank()) continue;
            link = feedUrl.resolve(link.trim()).toString();
            String guid = text(item, "guid");
            if (guid.isBlank()) guid = text(item, "id");
            String description = TextUtils.htmlToText(firstNonBlank(text(item, "description"), text(item, "content"),
                    text(item, "summary")));
            ads.add(new FetchedAd(
                    TextUtils.truncate(guid.isBlank() ? link : guid, 255),
                    link, title, null, null, description,
                    TextUtils.looksRemote(title + " " + description),
                    null, null, null, null, List.of(),
                    feedDate(firstNonBlank(text(item, "pubDate"), text(item, "published"), text(item, "updated")))));
        }
        return ads;
    }

    private static String text(Element parent, String tag) {
        Element e = parent.selectFirst(tag);
        return e == null ? "" : e.text();
    }

    private static LocalDateTime feedDate(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return ZonedDateTime.parse(s.trim(), DateTimeFormatter.RFC_1123_DATE_TIME)
                    .withZoneSameInstant(ZoneOffset.UTC).toLocalDateTime();
        } catch (Exception e) {
            return date(s.trim());
        }
    }

    private static String firstNonBlank(String... values) {
        for (String v : values) if (v != null && !v.isBlank()) return v;
        return "";
    }

    private static String joinNonBlank(String sep, String... values) {
        List<String> parts = Arrays.stream(values).filter(v -> v != null && !v.isBlank()).map(String::trim).toList();
        return parts.isEmpty() ? null : String.join(sep, parts);
    }
}
