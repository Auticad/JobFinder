package com.jobfinder.ai;

/** Un servizio che genera testo. Le funzioni del portale parlano solo con questa interfaccia (mai con un provider concreto). */
public interface AiProvider {

    /** Identificativo usato in app.ai.provider (none, claude, openai). */
    String id();

    /** true se il provider è configurato e può rispondere. */
    boolean available();

    /** Motivo per cui non è disponibile, da mostrare all'utente. */
    default String unavailableReason() {
        return "Le funzioni con IA non sono attive su questo portale";
    }

    /** true se il testo lascia il portale (serve il consenso dell'utente). */
    boolean external();

    /** Modello usato (per registro e cache); vuoto se non applicabile. */
    String model();

    AiCompletion complete(AiPrompt prompt, int maxOutputTokens);

    /** Costo della risposta in milionesimi di dollaro (1 token a 2 $ per milione di token = 2). */
    default long costMicroUsd(AiCompletion completion) {
        return 0;
    }
}
