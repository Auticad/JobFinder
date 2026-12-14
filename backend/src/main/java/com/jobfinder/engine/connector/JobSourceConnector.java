package com.jobfinder.engine.connector;

import java.util.List;

/**
 * Connettore verso una fonte di annunci. Ogni fonte è un'implementazione separata:
 * aggiungere una fonte significa aggiungere una classe, senza toccare il motore.
 */
public interface JobSourceConnector {

    /** Codice della fonte, uguale a job_sources.code. */
    String code();

    /** Restituisce gli annunci disponibili (eventualmente dalla cache). Il filtro lo fa il motore. */
    List<FetchedAd> fetch() throws ConnectorException;
}
