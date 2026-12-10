package com.jobfinder.engine.connector;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Annuncio letto da una fonte, già convertito nel formato comune.
 *
 * @param descriptionText descrizione completa in testo semplice (usata per il filtro; se ne salva solo un estratto)
 * @param countryCode     paese dell'annuncio se la fonte lo indica con certezza, altrimenti null
 */
public record FetchedAd(
        String externalId,
        String url,
        String title,
        String company,
        String location,
        String descriptionText,
        boolean remote,
        String salaryText,
        String contractText,
        AdContract contract,
        String countryCode,
        List<String> tags,
        LocalDateTime publishedAt) {}
