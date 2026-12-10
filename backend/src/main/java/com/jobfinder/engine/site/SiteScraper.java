package com.jobfinder.engine.site;

import com.jobfinder.engine.connector.ConnectorException;
import com.jobfinder.engine.connector.FetchedAd;

import java.net.URI;
import java.util.List;

/**
 * Lettore di un sito specifico tra i "Siti da monitorare" del robot.
 * L'utente incolla l'indirizzo di una ricerca già filtrata sul sito; il lettore ne estrae gli annunci.
 */
public interface SiteScraper {

    /** Codice della fonte con cui si salvano gli annunci (job_sources.code). */
    String sourceCode();

    /** True se l'indirizzo appartiene al sito gestito da questo lettore. */
    boolean supports(URI url);

    /** Legge gli annunci della pagina indicata. Il filtro dei criteri del robot lo fa il motore. */
    List<FetchedAd> fetch(String url) throws ConnectorException;
}
