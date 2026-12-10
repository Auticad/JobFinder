package com.jobfinder.ai;

import java.util.List;

/**
 * Richiesta a un modello.
 *
 * @param purpose        scopo (per quota e registro): LETTER, ATS, ...
 * @param promptVersion  versione del prompt: entra nella chiave della cache, così cambiare il prompt non riusa risposte vecchie
 * @param instructions   istruzioni di chi scrive il programma (fidate)
 * @param documents      testi di terzi, trattati come dati non fidati
 * @param task           richiesta finale, generata dal programma (fidata)
 */
public record AiRequest(String purpose, String promptVersion, String instructions, List<AiDocument> documents,
                        String task, int maxOutputTokens) {}
