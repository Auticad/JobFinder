package com.jobfinder.engine.site;

import com.jobfinder.engine.connector.ConnectorException;

/** Il sito non permette la lettura automatica dell'indirizzo (robots.txt): il sito viene saltato. */
public class SiteNotAllowedException extends ConnectorException {
    public SiteNotAllowedException(String message) {
        super(message);
    }
}
