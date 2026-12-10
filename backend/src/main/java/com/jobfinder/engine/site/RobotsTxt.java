package com.jobfinder.engine.site;

import com.jobfinder.engine.EngineConfig;
import org.springframework.http.HttpStatusCode;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;

/**
 * Controllo del robots.txt dei siti da monitorare, secondo lo standard RFC 9309:
 * si applicano le regole del gruppo "jobfinder" se c'è, altrimenti quelle di "*"; vince la regola più
 * lunga che corrisponde al percorso, e a parità vince Allow. robots.txt assente (4xx) = tutto permesso;
 * sito in errore (5xx o non raggiungibile) = per prudenza non si legge. Cache di 12 ore per sito.
 */
@Component
public class RobotsTxt {

    private static final String OUR_AGENT = "jobfinder";
    private static final Duration TTL = Duration.ofHours(12);

    record Rule(boolean allow, String pattern, Pattern regex) {}

    record Rules(List<Rule> rules, boolean disallowAll) {
        static final Rules ALLOW_ALL = new Rules(List.of(), false);
        static final Rules DISALLOW_ALL = new Rules(List.of(), true);
    }

    private record Cached(Rules rules, Instant at) {}

    private final RestClient http;
    private final Map<String, Cached> cache = new ConcurrentHashMap<>();

    public RobotsTxt(RestClient.Builder builder) {
        this.http = builder.defaultHeader("User-Agent", EngineConfig.USER_AGENT).build();
    }

    /** True se il robots.txt del sito permette di leggere l'indirizzo. */
    public boolean isAllowed(URI url) {
        String origin = url.getScheme() + "://" + url.getRawAuthority();
        Cached c = cache.get(origin);
        if (c == null || c.at().plus(TTL).isBefore(Instant.now())) {
            c = new Cached(load(origin), Instant.now());
            cache.put(origin, c);
        }
        String path = url.getRawPath() == null || url.getRawPath().isEmpty() ? "/" : url.getRawPath();
        if (url.getRawQuery() != null) path += "?" + url.getRawQuery();
        return allowed(c.rules(), path);
    }

    private Rules load(String origin) {
        try {
            var response = http.get().uri(URI.create(origin + "/robots.txt"))
                    .retrieve()
                    .onStatus(HttpStatusCode::isError, (req, res) -> {})
                    .toEntity(String.class);
            int status = response.getStatusCode().value();
            if (status >= 500) return Rules.DISALLOW_ALL;
            if (status >= 400 || response.getBody() == null) return Rules.ALLOW_ALL;
            return parse(response.getBody());
        } catch (Exception e) {
            return Rules.DISALLOW_ALL;
        }
    }

    static Rules parse(String text) {
        Map<String, List<Rule>> groups = new HashMap<>();
        List<String> currentAgents = new ArrayList<>();
        boolean lastWasAgent = false;
        for (String raw : text.split("\\r?\\n")) {
            String line = raw.replaceAll("#.*$", "").trim();
            int colon = line.indexOf(':');
            if (colon <= 0) continue;
            String field = line.substring(0, colon).trim().toLowerCase(Locale.ROOT);
            String value = line.substring(colon + 1).trim();
            switch (field) {
                case "user-agent" -> {
                    if (!lastWasAgent) currentAgents = new ArrayList<>();
                    currentAgents.add(value.toLowerCase(Locale.ROOT));
                    lastWasAgent = true;
                }
                case "allow", "disallow" -> {
                    lastWasAgent = false;
                    if (value.isEmpty()) continue; // "Disallow:" vuoto = nessun divieto
                    Rule rule = new Rule(field.equals("allow"), value, toRegex(value));
                    for (String agent : currentAgents) groups.computeIfAbsent(agent, k -> new ArrayList<>()).add(rule);
                }
                default -> lastWasAgent = false;
            }
        }
        List<Rule> ours = groups.entrySet().stream()
                .filter(e -> e.getKey().split("/")[0].equals(OUR_AGENT))
                .flatMap(e -> e.getValue().stream()).toList();
        if (ours.isEmpty()) ours = groups.getOrDefault("*", List.of());
        return new Rules(ours, false);
    }

    static boolean allowed(Rules rules, String path) {
        if (rules.disallowAll()) return false;
        Rule best = null;
        for (Rule r : rules.rules()) {
            if (!r.regex().matcher(path).lookingAt()) continue;
            if (best == null || r.pattern().length() > best.pattern().length()
                    || (r.pattern().length() == best.pattern().length() && r.allow())) {
                best = r;
            }
        }
        return best == null || best.allow();
    }

    /** "*" = qualunque sequenza, "$" finale = fine del percorso; il resto è letterale. */
    private static Pattern toRegex(String pattern) {
        boolean anchored = pattern.endsWith("$");
        String p = anchored ? pattern.substring(0, pattern.length() - 1) : pattern;
        StringBuilder sb = new StringBuilder();
        for (String part : p.split("\\*", -1)) {
            if (!sb.isEmpty()) sb.append(".*");
            sb.append(Pattern.quote(part));
        }
        if (anchored) sb.append("$");
        return Pattern.compile(sb.toString());
    }
}
