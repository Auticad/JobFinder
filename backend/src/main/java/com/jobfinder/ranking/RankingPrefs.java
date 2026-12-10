package com.jobfinder.ranking;

import com.jobfinder.robot.ContractType;

import java.util.EnumMap;
import java.util.Map;
import java.util.Set;

/**
 * Preferenze di classifica dell'utente: peso di ogni criterio (0-5), tipi di contratto graditi, minimo annuo.
 * Competenze, ruoli, zone e preferenza sul remoto non stanno qui: si leggono dal profilo, così si scrivono una volta sola.
 */
public record RankingPrefs(Map<Criterion, Integer> weights, Set<ContractType> wantedContracts, Integer minSalaryYear) {

    public static final int MAX_WEIGHT = 5;

    public RankingPrefs {
        EnumMap<Criterion, Integer> w = new EnumMap<>(Criterion.class);
        for (Criterion c : Criterion.values()) w.put(c, weights == null ? defaultWeight(c) : weights.getOrDefault(c, defaultWeight(c)));
        weights = java.util.Collections.unmodifiableMap(w);
        wantedContracts = wantedContracts == null ? Set.of() : Set.copyOf(wantedContracts);
    }

    public static int defaultWeight(Criterion c) {
        return switch (c) {
            case SKILLS -> 5;
            case ROLE -> 4;
            case LOCATION, REMOTE -> 3;
            case CONTRACT, SALARY -> 2;
            case FRESHNESS -> 1;
            case SEMANTIC -> 0;   // facoltativo: lo attiva l'utente
        };
    }

    public static RankingPrefs defaults() {
        return new RankingPrefs(null, Set.of(), null);
    }

    public int weight(Criterion c) {
        return weights.get(c);
    }
}
