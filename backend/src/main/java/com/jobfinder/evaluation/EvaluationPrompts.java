package com.jobfinder.evaluation;

import com.jobfinder.ads.AdDtos.AdItem;

import java.util.ArrayList;
import java.util.List;

/**
 * Istruzioni per ricavare i requisiti da un annuncio. All'IA va solo l'annuncio (dato non fidato): il CV non esce
 * dal portale, perché il confronto con i requisiti lo fa il programma. Cambiando il testo si cambia {@link #VERSION}.
 */
final class EvaluationPrompts {

    static final String VERSION = "ats-v2";
    static final String PURPOSE = "ATS";
    static final int MAX_OUTPUT_TOKENS = 2000;
    /** Caratteri della descrizione completa letti e inviati: abbastanza per gli annunci tipici, con un tetto sul costo. */
    static final int MAX_DESCRIPTION_CHARS = 8000;

    private EvaluationPrompts() {}

    static final String INSTRUCTIONS = """
            Sei un assistente che legge un annuncio di lavoro e ne elenca i requisiti richiesti al candidato.
            Rispondi solo con un oggetto JSON di questa forma, senza commenti né Markdown:
            {"requirements":[{"label":"...","type":"MUST","terms":["...","..."],"quote":"..."}]}

            Regole:
            - Elenca da 1 a 15 requisiti che riguardano il candidato: competenze tecniche, strumenti, linguaggi, titoli di studio, certificazioni, lingue, anni o tipo di esperienza. Non elencare benefit, descrizione dell'azienda, sede o orari.
            - "label": nome breve del requisito (massimo 8 parole).
            - "type": "MUST" se è richiesto, necessario o obbligatorio, oppure se è elencato tra i requisiti senza altre indicazioni; "NICE" se è gradito, preferenziale, un plus o "nice to have".
            - "terms": le parole o frasi con cui il requisito può comparire scritto in un CV, da 1 a 8: includi sigle, varianti di scrittura, plurale e traduzione italiano/inglese (esempio per "Power BI": ["Power BI","PowerBI","Microsoft Power BI"]). Solo forme specifiche: niente parole generiche come "esperienza" o "conoscenza" da sole.
            - "quote": una frase o parte di frase COPIATA IDENTICA dal documento annuncio, di almeno due parole, che giustifica il requisito (massimo 200 caratteri). Non parafrasare, non tradurre, non correggere.
            - Non inventare requisiti che non sono nell'annuncio. Se l'annuncio non contiene requisiti riconoscibili, rispondi {"requirements":[]}.
            """;

    static final String TASK = "Elenca i requisiti dell'annuncio nel documento annuncio, nel formato JSON indicato.";

    /**
     * Il testo dell'annuncio come lo vede il modello: lo stesso su cui si controllano le citazioni. Se il portale ha la
     * descrizione completa (annunci raccolti dopo la V16) si usa quella, fino a {@link #MAX_DESCRIPTION_CHARS}; altrimenti l'estratto.
     */
    static String adText(AdItem ad, String fullDescription) {
        List<String> rows = new ArrayList<>();
        rows.add("Titolo: " + nz(ad.title()));
        if (has(ad.company())) rows.add("Azienda: " + ad.company());
        if (has(ad.location())) rows.add("Località: " + ad.location());
        if (has(ad.contractText())) rows.add("Contratto: " + ad.contractText());
        if (has(fullDescription)) {
            String d = fullDescription.strip();
            rows.add("Descrizione:\n" + (d.length() > MAX_DESCRIPTION_CHARS ? d.substring(0, MAX_DESCRIPTION_CHARS) : d));
        } else if (has(ad.excerpt())) {
            rows.add("Descrizione (estratto):\n" + ad.excerpt());
        }
        return String.join("\n", rows);
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
