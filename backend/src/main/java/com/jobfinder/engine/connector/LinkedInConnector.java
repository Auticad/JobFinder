package com.jobfinder.engine.connector;

import org.jsoup.Jsoup;
import org.jsoup.nodes.Element;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.util.UriComponentsBuilder;

import java.net.URI;
import java.net.http.HttpClient;
import java.time.Duration;
import java.time.LocalDate;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * LinkedIn: offerte pubbliche (senza login), cercate con parole chiave e zona del robot.
 * Il robots.txt di LinkedIn vieta l'accesso automatico senza il loro permesso: la fonte parte <b>spenta</b> e va
 * accesa solo da chi ha quel permesso. Per questo il connettore è prudente e non insiste (massimo 10 pagine):
 * <ul>
 *   <li>pagina 1 = ricerca pubblica (https://it.linkedin.com/jobs/search?keywords=…&location=…, circa 60 offerte);</li>
 *   <li>pagine successive = elenco "altri risultati" (jobs-guest/…/seeMoreJobPostings) con il parametro start;</li>
 *   <li>almeno {@value #INTERVAL_MS} ms tra due richieste, cache di 1 ora per ricerca;</li>
 *   <li>se LinkedIn limita le richieste (429) o rimanda al login, si ferma e tiene ciò che ha letto;</li>
 *   <li>User-Agent dichiarato e configurabile (app.linkedin.user-agent).</li>
 * </ul>
 * Dall'elenco si hanno titolo, azienda, località, data e link, non la descrizione: le parole chiave le ha già
 * cercate LinkedIn nel testo completo, per cui vengono passate al filtro come tag.
 */
@Component
public class LinkedInConnector implements RobotQueryConnector {

    private static final Logger log = LoggerFactory.getLogger(LinkedInConnector.class);
    private static final String SEARCH = "https://it.linkedin.com/jobs/search";
    private static final String MORE = "https://it.linkedin.com/jobs-guest/jobs/api/seeMoreJobPostings/search";
    static final long INTERVAL_MS = 5_000;
    /**
     * geoId di LinkedIn per le zone che la ricerca a testo libero interpreta male
     * (es. "Roma, Lazio, Italia" diventa Genzano di Roma). Chiave: nome della provincia in minuscolo.
     */
    private static final Map<String, String> GEO_IDS = Map.of("roma", "90009956");
    /** Titolo della pagina: "Offerte di lavoro per Java qui: Viterbo, Lazio, Italia (…)". */
    private static final Pattern RESOLVED_PLACE = Pattern.compile("qui:\\s*([^(]+?)\\s*\\(");

    /** Una località da provare: testo, geoId facoltativo e nome che LinkedIn deve riconoscere. */
    record Place(String location, String geoId, String expected) {}

    private final RestClient http;
    private final int maxPages;
    private final QueryCache cache = new QueryCache(Duration.ofHours(1));
    private long lastRequestAt;

    public LinkedInConnector(@Value("${app.linkedin.max-pages:10}") int maxPages,
                             @Value("${app.linkedin.user-agent:JobFinder/0.1}") String userAgent) {
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .followRedirects(HttpClient.Redirect.NEVER) // un reindirizzamento = pagina di login: ci si ferma
                .build();
        JdkClientHttpRequestFactory factory = new JdkClientHttpRequestFactory(client);
        factory.setReadTimeout(Duration.ofSeconds(30));
        this.http = RestClient.builder().requestFactory(factory)
                .defaultHeader("User-Agent", userAgent)
                .defaultHeader("Accept-Language", "it-IT,it;q=0.9")
                .build();
        this.maxPages = Math.max(1, maxPages);
    }

    @Override
    public String code() {
        return "LINKEDIN";
    }

    @Override
    public List<FetchedAd> search(RobotQuery q) {
        List<Place> places = places(q);
        String key = q.keywords().trim().toLowerCase(Locale.ROOT) + "|" + places.get(0).location().toLowerCase(Locale.ROOT);
        return cache.get(key, () -> download(q.keywords().trim(), places, q, maxPages));
    }

    @Override
    public List<FetchedAd> test() {
        return download("developer", List.of(new Place("Italia", null, null)), new RobotQuery("developer", "IT", null, null), 1);
    }

    /**
     * Località da provare in ordine. La ricerca a testo libero di LinkedIn sbaglia spesso ("Roma" = Roma, Texas;
     * "Milano, Lombardia, Italia" = Boltiere): per questo si scrive sempre "provincia, regione, paese", si usa il
     * geoId dove è noto e, se LinkedIn capisce un altro posto, si ripiega sulla regione e poi sul paese.
     */
    static List<Place> places(RobotQuery q) {
        String cc = q.countryCode() == null ? "IT" : q.countryCode();
        String country = Locale.of("", cc).getDisplayCountry(Locale.ITALIAN);
        List<Place> places = new ArrayList<>();
        if (q.provinceName() != null) {
            String loc = q.provinceName() + (q.regionName() != null ? ", " + q.regionName() : "") + ", " + country;
            places.add(new Place(loc, GEO_IDS.get(q.provinceName().toLowerCase(Locale.ROOT)), q.provinceName()));
        }
        if (q.regionName() != null) places.add(new Place(q.regionName() + ", " + country, null, q.regionName()));
        places.add(new Place(country, null, null));
        return places;
    }

    /** true se il posto capito da LinkedIn (dal titolo della pagina) è quello voluto. */
    static boolean placeMatches(Place place, String html) {
        if (place.expected() == null || place.geoId() != null) return true;
        Matcher m = RESOLVED_PLACE.matcher(Jsoup.parse(html).title());
        if (!m.find()) return true; // titolo diverso dal solito: ci si fida
        String first = m.group(1).split(",")[0].trim();
        return TextUtils.normalize(first).equals(TextUtils.normalize(place.expected()));
    }

    private List<FetchedAd> download(String keywords, List<Place> places, RobotQuery q, int pages) {
        String countryCode = q.countryCode() == null ? "IT" : q.countryCode();
        List<String> tags = List.of(keywords);
        Map<String, FetchedAd> ads = new LinkedHashMap<>();
        Iterator<Place> candidates = places.iterator();
        Place place = candidates.next();

        for (int page = 1; page <= pages; page++) {
            UriComponentsBuilder b = UriComponentsBuilder.fromUriString(page == 1 ? SEARCH : MORE)
                    .queryParam("keywords", keywords)
                    .queryParam("location", place.location())
                    .queryParam("f_TPR", "r2592000") // ultimi 30 giorni
                    .queryParam(page == 1 ? "position" : "start", page == 1 ? 1 : ads.size());
            if (place.geoId() != null) b.queryParam("geoId", place.geoId());
            URI uri = b.encode().build().toUri();
            ResponseEntity<String> res = get(uri);
            int status = res.getStatusCode().value();
            if (status != 200) {
                String why = status == 429 ? "LinkedIn ha limitato le richieste (429)"
                        : status >= 300 && status < 400 ? "LinkedIn ha chiesto il login" : "errore " + status;
                if (page == 1) throw new ConnectorException(why + ": nessun annuncio letto, riprova più tardi");
                log.warn("LinkedIn: mi fermo a pagina {} ({}), tengo {} annunci", page, why, ads.size());
                break;
            }
            String html = res.getBody() == null ? "" : res.getBody();
            if (page == 1 && !placeMatches(place, html) && candidates.hasNext()) {
                Place next = candidates.next();
                log.info("LinkedIn ha interpretato \"{}\" come un altro posto: provo \"{}\"", place.location(), next.location());
                place = next;
                page = 0; // si ricomincia dalla pagina 1 con la nuova località
                continue;
            }
            int before = ads.size();
            for (Element card : Jsoup.parse(html).select("[data-entity-urn^=urn:li:jobPosting:]")) {
                FetchedAd ad = toAd(card, countryCode, tags);
                if (ad != null) ads.putIfAbsent(ad.externalId(), ad);
            }
            if (ads.size() == before) break; // nessun risultato nuovo: fine della ricerca
        }
        log.info("LinkedIn: {} annunci per \"{}\" a {}", ads.size(), keywords, place.location());
        return List.copyOf(ads.values());
    }

    private synchronized ResponseEntity<String> get(URI uri) {
        long wait = lastRequestAt + INTERVAL_MS - System.currentTimeMillis();
        if (wait > 0) {
            try {
                Thread.sleep(wait);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new ConnectorException("Lettura interrotta", e);
            }
        }
        try {
            return http.get().uri(uri).header("Accept", "text/html")
                    .retrieve()
                    .onStatus(s -> true, (req, r) -> {}) // gli stati li valuta download()
                    .toEntity(String.class);
        } catch (Exception e) {
            throw new ConnectorException("LinkedIn non raggiungibile: " + e.getMessage(), e);
        } finally {
            lastRequestAt = System.currentTimeMillis();
        }
    }

    private static FetchedAd toAd(Element card, String countryCode, List<String> tags) {
        String urn = card.attr("data-entity-urn");
        String id = urn.substring(urn.lastIndexOf(':') + 1);
        String title = text(card, ".base-search-card__title");
        if (id.isBlank() || title == null) return null;
        Element link = card.selectFirst("a.base-card__full-link[href], a[href*=/jobs/view/]");
        String url = link != null ? link.attr("href").replaceAll("\\?.*$", "") : "https://www.linkedin.com/jobs/view/" + id;
        String location = text(card, ".job-search-card__location");
        Element time = card.selectFirst("time[datetime]");
        LocalDate date = null;
        if (time != null) {
            try {
                date = LocalDate.parse(time.attr("datetime"));
            } catch (Exception ignored) {
            }
        }
        return new FetchedAd(
                id,
                url,
                title,
                text(card, ".base-search-card__subtitle"),
                location,
                "",
                TextUtils.looksRemote(title + " " + location) || (location != null && TextUtils.normalize(location).contains("remot")),
                text(card, ".job-search-card__salary-info"),
                null,
                null,
                countryCode,
                tags,
                date == null ? null : date.atStartOfDay());
    }

    private static String text(Element card, String css) {
        Element e = card.selectFirst(css);
        if (e == null) return null;
        String t = e.text().trim();
        return t.isEmpty() ? null : t;
    }
}
