package com.jobfinder.engine.connector;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Supplier;

/**
 * Cache dei risultati per ricerca (chiave = richiesta alla fonte): robot con la stessa ricerca
 * condividono il risultato e la fonte non viene interrogata più del necessario.
 */
public class QueryCache {

    private record Entry(List<FetchedAd> ads, Instant at) {}

    private final Duration ttl;
    private final Map<String, Entry> entries = new ConcurrentHashMap<>();

    public QueryCache(Duration ttl) {
        this.ttl = ttl;
    }

    public List<FetchedAd> get(String key, Supplier<List<FetchedAd>> loader) {
        Instant now = Instant.now();
        Entry e = entries.get(key);
        if (e != null && e.at().plus(ttl).isAfter(now)) return e.ads();
        List<FetchedAd> ads = List.copyOf(loader.get());
        entries.put(key, new Entry(ads, now));
        entries.values().removeIf(old -> old.at().plus(ttl).isBefore(now));
        return ads;
    }

    public void clear() {
        entries.clear();
    }
}
