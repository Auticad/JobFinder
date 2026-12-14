package com.jobfinder.engine.connector;

/**
 * Ricerca di un singolo robot, per le fonti che cercano lato loro (es. Subito.it) invece di scaricare
 * un elenco completo. I campi geografici sono null se il robot non li ha scelti.
 */
public record RobotQuery(String keywords, String countryCode, String regionName, String provinceName) {}
