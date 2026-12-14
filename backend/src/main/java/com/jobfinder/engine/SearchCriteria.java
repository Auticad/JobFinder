package com.jobfinder.engine;

import com.jobfinder.robot.ContractType;
import com.jobfinder.robot.RemoteOption;

import java.util.List;
import java.util.Set;

/**
 * Criteri di un robot, già normalizzati per il filtro.
 *
 * @param countryNames nomi del paese in più lingue (per riconoscerlo nel testo della località)
 * @param placeNames   nomi dei luoghi accettati: provincia scelta, oppure regione e sue province,
 *                     oppure (solo paese) regioni e province del paese
 * @param placeLevelBelowCountry true se l'utente ha scelto una regione o una provincia
 */
public record SearchCriteria(
        List<String> keywordTokens,
        List<String> excludedPhrases,
        String countryCode,
        Set<String> countryNames,
        Set<String> placeNames,
        boolean placeLevelBelowCountry,
        RemoteOption remoteOption,
        ContractType contractType) {

    public boolean hasLocation() {
        return countryCode != null || !placeNames.isEmpty();
    }
}
