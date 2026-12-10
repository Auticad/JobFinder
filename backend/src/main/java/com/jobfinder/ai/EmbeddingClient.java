package com.jobfinder.ai;

import java.util.List;

/**
 * Un servizio che trasforma testi in vettori (embeddings). Il testo lascia il portale: serve il consenso dell'utente.
 * Le funzioni del portale parlano solo con questa interfaccia.
 */
public interface EmbeddingClient {

    /** Vettori nello stesso ordine dei testi, token usati e modello che ha risposto. */
    record Result(List<float[]> vectors, int totalTokens, String model) {}

    /** true se il servizio è configurato. */
    boolean available();

    /** Motivo per cui non è disponibile, da mostrare all'utente. */
    String unavailableReason();

    /** Modello usato (fa parte dell'identità di un vettore: vettori di modelli diversi non si confrontano). */
    String model();

    /** Costo in milionesimi di dollaro per i token indicati. */
    long costMicroUsd(int tokens);

    Result embed(List<String> inputs);
}
