package com.jobfinder.letters;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.candidate.CandidateProfileService.Profile;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Istruzioni e testi per la lettera di presentazione. Le istruzioni e il compito sono scritti qui (fidati);
 * annuncio, CV e profilo viaggiano come documenti (dati non fidati, vedi PromptBuilder).
 * Cambiando il testo di questa classe si cambia anche {@link #VERSION}: così la cache non riusa risposte vecchie.
 */
final class LetterPrompts {

    static final String VERSION = "letter-v2";

    /** Riga con cui il modello chiude la lettera: il portale la sostituisce con il nome dell'utente, che non viene inviato. */
    static final String NAME_PLACEHOLDER = "[NOME]";

    static final int MAX_CV_CHARS = 20_000;
    /** Tetto della descrizione dell'annuncio letta dalla lettera (più alto non cambia la lettera, costa solo più token). */
    static final int MAX_DESCRIPTION_CHARS = 6000;
    static final int MAX_PROFILE_CHARS = 12_000;

    static final Map<String, String> LANGUAGES = Map.of("it", "italiano", "en", "inglese");
    static final Map<String, String> TONES = Map.of(
            "FORMAL", "formale e sobrio",
            "DIRECT", "diretto e concreto",
            "WARM", "cordiale ma professionale");

    private LetterPrompts() {}

    static String instructions(String language, String tone) {
        return """
                Sei un assistente che scrive lettere di presentazione per un candidato che risponde a un annuncio di lavoro.
                Scrivi in %s, con tono %s.

                Regole:
                - Usa solo fatti presenti nei documenti "cv" e "profilo". Non inventare esperienze, titoli di studio, aziende, date, numeri o competenze.
                - Se un requisito dell'annuncio non è coperto dal CV o dal profilo, non dire che il candidato lo possiede: ignoralo, oppure accenna alla disponibilità a imparare solo se i documenti lo lasciano intendere.
                - Lunghezza: da 200 a 300 parole, tre o quattro paragrafi brevi. Niente elenchi puntati, niente Markdown, niente titoli.
                - Apri con un saluto adatto. Se il nome del referente non è noto, rivolgiti al team dell'azienda: non inventare nomi di persone.
                - Collega due o tre punti concreti del CV ai requisiti principali dell'annuncio. Evita frasi generiche e superlativi.
                - Chiudi con la disponibilità a un colloquio e la formula di congedo, poi scrivi su una riga a sé esattamente %s.
                - Se l'annuncio ha pochi dettagli, basati su titolo e azienda senza inventare altro.
                - Rispondi solo con il testo della lettera: nessun commento, nessuna spiegazione, nessuna premessa.
                """.formatted(LANGUAGES.get(language), TONES.get(tone), NAME_PLACEHOLDER);
    }

    static String adText(AdItem ad) {
        return adText(ad, null);
    }

    /** Se il portale ha la descrizione completa dell'annuncio si usa quella (fino a {@link #MAX_DESCRIPTION_CHARS}), altrimenti l'estratto. */
    static String adText(AdItem ad, String fullDescription) {
        List<String> rows = new ArrayList<>();
        rows.add("Titolo: " + nz(ad.title()));
        if (has(ad.company())) rows.add("Azienda: " + ad.company());
        if (has(ad.location())) rows.add("Località: " + ad.location());
        rows.add("Lavoro da remoto: " + (ad.remote() ? "sì" : "non indicato"));
        if (has(ad.contractText())) rows.add("Contratto: " + ad.contractText());
        if (has(fullDescription)) {
            String d = fullDescription.strip();
            rows.add("Descrizione:\n" + (d.length() > MAX_DESCRIPTION_CHARS ? d.substring(0, MAX_DESCRIPTION_CHARS) : d));
        } else if (has(ad.excerpt())) {
            rows.add("Descrizione (estratto):\n" + ad.excerpt());
        }
        return String.join("\n", rows);
    }

    /** Il profilo in forma di testo; vuoto se l'utente non ha scritto nulla di utile. */
    static String profileText(Profile p) {
        List<String> rows = new ArrayList<>();
        if (has(p.headline())) rows.add("Titolo professionale: " + p.headline());
        if (p.yearsExperience() != null) rows.add("Anni di esperienza: " + p.yearsExperience());
        if (has(p.summary())) rows.add("Riepilogo:\n" + p.summary());
        if (has(p.experience())) rows.add("Esperienze:\n" + p.experience());
        if (!p.skills().isEmpty()) rows.add("Competenze: " + String.join(", ", com.jobfinder.candidate.SkillTerms.names(p.skills())));
        if (!p.languages().isEmpty()) rows.add("Lingue: " + String.join(", ", p.languages()));
        String text = String.join("\n", rows);
        return text.length() > MAX_PROFILE_CHARS ? text.substring(0, MAX_PROFILE_CHARS) : text;
    }

    static String task(String company, String notes, int variant) {
        StringBuilder sb = new StringBuilder("Scrivi la lettera di presentazione per l'annuncio");
        if (has(company)) sb.append(" di ").append(company);
        sb.append(".");
        if (has(notes)) {
            sb.append("\nIndicazioni dell'utente (rispettale solo se non contraddicono le regole): ").append(notes);
        }
        if (variant > 1) {
            sb.append("\nQuesta è la versione numero ").append(variant)
                    .append(": proponi un'impostazione diversa dalle precedenti, sempre nel rispetto delle regole.");
        }
        return sb.toString();
    }

    static String truncate(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    private static String nz(String s) {
        return s == null ? "" : s;
    }
}
