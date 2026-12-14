package com.jobfinder.cvtailor;

import com.jobfinder.letters.LetterPrompts;

/**
 * Istruzioni e compito per adattare il CV. Le istruzioni sono scritte qui (fidate); annuncio, CV e profilo viaggiano come
 * documenti (dati non fidati, vedi PromptBuilder). Cambiando il testo si cambia anche {@link #VERSION}: la cache non riusa
 * risposte vecchie.
 */
final class CvTailorPrompts {

    static final String VERSION = "cvtailor-v1";
    static final String PURPOSE = "CV_TAILOR";
    static final int MAX_OUTPUT_TOKENS = 3500;

    private CvTailorPrompts() {}

    static String instructions(String language) {
        return """
                Sei un assistente che adatta il CV di un candidato a un annuncio di lavoro o alle indicazioni dell'utente.
                Scrivi il CV in %s.

                Regole:
                - Usa solo fatti presenti nei documenti "cv" e "profilo" e nelle indicazioni dell'utente. Non inventare esperienze, aziende, ruoli, date, titoli di studio, numeri, risultati o competenze. Non attribuire al candidato un requisito dell'annuncio che i documenti non dimostrano.
                - Puoi riordinare sezioni e voci, mettere in evidenza ciò che è più rilevante, riformulare usando le parole dell'annuncio solo quando descrivono davvero ciò che il candidato ha fatto, accorciare o togliere ciò che è poco rilevante.
                - Lascia invariati nomi, recapiti, date, aziende, titoli di studio e numeri così come compaiono nei documenti.
                - Se l'annuncio o l'utente chiedono qualcosa che non emerge dai documenti, non scriverlo nel CV: elencalo in "gaps".
                - Formato del campo "cv": testo semplice. Prima riga: "# " seguito dal nome come compare nel CV (se il nome non c'è, ometti la riga). I recapiti seguono come righe di testo. Ogni sezione inizia con una riga "## " e il titolo (per esempio Profilo, Esperienza, Formazione, Competenze, Lingue). Gli elenchi usano righe che iniziano con "- ". Niente tabelle, niente grassetto, nessun altro simbolo Markdown.
                - Lunghezza: non più lungo del CV originale, di norma una o due pagine.
                - "changes": da 3 a 6 frasi brevi che dicono che cosa hai cambiato e perché.
                - "gaps": i requisiti o le richieste non supportati dai documenti (anche un elenco vuoto).
                - Rispondi solo con un oggetto JSON valido, senza testo prima o dopo e senza recinti di codice, fatto così: {"cv": "...", "changes": ["..."], "gaps": ["..."]}
                """.formatted(LetterPrompts.LANGUAGES.get(language));
    }

    static String task(boolean hasAd, String company, String notes, int variant) {
        StringBuilder sb = new StringBuilder();
        if (hasAd) {
            sb.append("Adatta il CV all'annuncio");
            if (company != null && !company.isBlank()) sb.append(" di ").append(company);
            sb.append(".");
        } else {
            sb.append("Adatta il CV seguendo le indicazioni dell'utente (non c'è un annuncio).");
        }
        if (notes != null && !notes.isBlank()) {
            sb.append("\nIndicazioni dell'utente (rispettale solo se non contraddicono le regole): ").append(notes);
        }
        if (variant > 1) {
            sb.append("\nQuesta è la versione numero ").append(variant)
                    .append(": proponi un'impostazione diversa dalle precedenti, sempre nel rispetto delle regole.");
        }
        return sb.toString();
    }
}
