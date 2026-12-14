package com.jobfinder.engine.connector;

import java.util.List;

/**
 * Fonte interrogata con la ricerca del robot (parole chiave e zona). Gli annunci restituiti passano
 * comunque dal filtro del motore, come per le altre fonti.
 */
public interface RobotQueryConnector {

    /** Codice della fonte, uguale a job_sources.code. */
    String code();

    /** Motivo per cui la fonte non si applica a questa ricerca (es. paese non coperto), altrimenti null. */
    default String skipReason(RobotQuery query) {
        return null;
    }

    List<FetchedAd> search(RobotQuery query) throws ConnectorException;

    /** Ricerca di prova per le Impostazioni ("developer" in Italia); le fonti con cache la saltano. */
    default List<FetchedAd> test() throws ConnectorException {
        return search(new RobotQuery("developer", "IT", null, null));
    }
}
