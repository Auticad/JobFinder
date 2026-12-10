package com.jobfinder.ranking;

/** I criteri della classifica. Ognuno ha un peso scelto dall'utente (0 = escluso, 5 = massima importanza). */
public enum Criterion {
    SKILLS("Competenze", "Quante delle tue competenze compaiono nel titolo o nella descrizione dell'annuncio."),
    ROLE("Ruolo", "Quanto il titolo dell'annuncio assomiglia a uno dei ruoli che cerchi."),
    LOCATION("Zona", "Se la località dell'annuncio è una di quelle che hai indicato nel profilo."),
    REMOTE("Lavoro da remoto", "Quanto l'annuncio rispetta la tua preferenza tra sede, ibrido e remoto."),
    CONTRACT("Contratto", "Se il tipo di contratto è tra quelli che preferisci."),
    SALARY("Stipendio", "Se la retribuzione indicata nell'annuncio raggiunge il tuo minimo annuo."),
    FRESHNESS("Freschezza", "Quanto è recente la pubblicazione (il valore scende a zero dopo 30 giorni)."),
    SEMANTIC("Affinità semantica", "Quanto il significato del testo dell'annuncio è vicino al tuo profilo, anche con parole diverse. "
            + "Facoltativo: serve il consenso all'invio dei testi a OpenAI e il calcolo nella pagina Classifica.");

    private final String label;
    private final String description;

    Criterion(String label, String description) {
        this.label = label;
        this.description = description;
    }

    public String label() {
        return label;
    }

    public String description() {
        return description;
    }
}
