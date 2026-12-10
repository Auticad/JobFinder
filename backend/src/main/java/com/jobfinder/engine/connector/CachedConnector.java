package com.jobfinder.engine.connector;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.time.Instant;
import java.util.List;

/**
 * Base per i connettori che scaricano l'elenco completo della fonte e lo condividono tra tutti i robot.
 * Così si rispettano i limiti di richieste delle fonti, indipendentemente dal numero di robot.
 */
public abstract class CachedConnector implements JobSourceConnector {

    private final Logger log = LoggerFactory.getLogger(getClass());
    private final Duration ttl;
    private volatile List<FetchedAd> cached;
    private volatile Instant cachedAt;

    protected CachedConnector(Duration ttl) {
        this.ttl = ttl;
    }

    protected abstract List<FetchedAd> download();

    @Override
    public synchronized List<FetchedAd> fetch() {
        if (cached != null && cachedAt.plus(ttl).isAfter(Instant.now())) {
            return cached;
        }
        try {
            List<FetchedAd> fresh = List.copyOf(download());
            cached = fresh;
            cachedAt = Instant.now();
            log.info("{}: scaricati {} annunci", code(), fresh.size());
            return fresh;
        } catch (ConnectorException e) {
            throw e;
        } catch (Exception e) {
            throw new ConnectorException("Errore nella lettura della fonte: " + e.getMessage(), e);
        }
    }
}
