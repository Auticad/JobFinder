package com.jobfinder.evaluation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Controlli di leggibilità del CV, fatti dal portale senza IA e senza inviare nulla a nessuno.
 * Misurano solo cose verificabili sul testo estratto dal file: non esiste un "punteggio ATS" universale, perché
 * ogni ATS legge i file a modo suo e il suo algoritmo non è pubblico. Ogni controllo dice cosa ha visto (evidenza)
 * e, se non è a posto, cosa fare.
 * <p>
 * Limite dichiarato: si guarda il testo, non l'impaginazione. Colonne, tabelle e caselle di testo possono
 * confondere un ATS anche quando il testo estratto sembra a posto.
 */
public final class CvReadability {

    public static final String OK = "OK";
    public static final String WARN = "WARN";
    public static final String FAIL = "FAIL";

    /** Un controllo: id stabile, titolo, esito (OK/WARN/FAIL), cosa è stato osservato e cosa fare. */
    public record Check(String id, String label, String status, String evidence, String advice) {}

    public record Report(List<Check> checks, int ok, int warn, int fail) {}

    /** Dati del file: pagine solo per i PDF (null se non note). */
    public record FileInfo(String filename, String contentType, int sizeBytes, Integer pages) {}

    static final long BIG_FILE_BYTES = 2L * 1024 * 1024;
    static final int MIN_CHARS = 800;
    static final int MIN_CHARS_PER_PAGE = 500;
    static final int LONG_CV_PAGES = 3;

    private static final Pattern EMAIL = Pattern.compile("[A-Za-z0-9._%+-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}");
    private static final Pattern PHONE = Pattern.compile("(?:\\+|00)?\\d[\\d\\s./-]{7,}\\d");
    private static final Pattern DATE_LIKE = Pattern.compile("\\b\\d{1,2}[/.-]\\d{1,2}[/.-](?:19|20)\\d{2}\\b|\\b\\d{1,2}[/.-](?:19|20)\\d{2}\\b|\\b(?:19|20)\\d{2}\\b");
    private static final Pattern YEAR = Pattern.compile("\\b(?:19|20)\\d{2}\\b");
    private static final Pattern SINGLE_LETTERS = Pattern.compile("(?<![\\p{L}\\p{N}])\\p{L}(?: \\p{L}){5,}(?![\\p{L}\\p{N}])");

    private static final List<Section> SECTIONS = List.of(
            new Section("esperienza", "Esperienza", List.of("esperienz", "work experience", "experience", "carriera", "career", "professional background")),
            new Section("formazione", "Formazione", List.of("formazione", "istruzione", "education", "studi", "titoli di studio", "academic")),
            new Section("competenze", "Competenze", List.of("competenz", "skills", "capacita", "abilita", "conoscenze", "tecnologie", "technical")));

    private record Section(String id, String label, List<String> keys) {}

    private CvReadability() {}

    public static Report analyze(FileInfo file, String text) {
        String t = text == null ? "" : text;
        List<Check> checks = new ArrayList<>();
        checks.add(format(file));
        checks.add(size(file));
        checks.add(textAmount(file, t));
        checks.add(garbled(t));
        checks.add(spacedLetters(t));
        checks.add(length(file));
        checks.add(email(t));
        checks.add(phone(t));
        checks.add(sections(t));
        checks.add(dates(t));
        int ok = 0, warn = 0, fail = 0;
        for (Check c : checks) {
            switch (c.status()) {
                case OK -> ok++;
                case WARN -> warn++;
                default -> fail++;
            }
        }
        return new Report(checks, ok, warn, fail);
    }

    // ---------- singoli controlli ----------

    private static Check format(FileInfo f) {
        boolean pdf = "application/pdf".equals(f.contentType());
        return new Check("format", "Formato del file", OK,
                (pdf ? "PDF con testo selezionabile" : "Documento Word (DOCX)") + ": sono i formati che i portali di candidatura leggono più spesso.",
                null);
    }

    private static Check size(FileInfo f) {
        double mb = f.sizeBytes() / (1024.0 * 1024.0);
        String shown = f.sizeBytes() < 1024 * 1024 ? Math.max(1, f.sizeBytes() / 1024) + " KB" : String.format(Locale.ITALIAN, "%.1f MB", mb);
        if (f.sizeBytes() > BIG_FILE_BYTES) {
            return new Check("size", "Peso del file", WARN, "Il file pesa " + shown + ".",
                    "Alcuni moduli di candidatura rifiutano file grandi: se possibile salva una versione sotto i 2 MB (immagini e font incorporati pesano molto).");
        }
        return new Check("size", "Peso del file", OK, "Il file pesa " + shown + ".", null);
    }

    private static Check textAmount(FileInfo f, String t) {
        int chars = t.length();
        Integer pages = f.pages();
        if (chars < MIN_CHARS) {
            return new Check("text", "Testo leggibile", WARN, "Nel file ho trovato solo " + chars + " caratteri di testo.",
                    "Un CV completo ne ha di norma molti di più: parti del documento potrebbero essere immagini. Riscrivi quelle parti come testo.");
        }
        if (pages != null && pages > 0 && chars / pages < MIN_CHARS_PER_PAGE) {
            return new Check("text", "Testo leggibile", WARN,
                    "Ho trovato " + chars + " caratteri su " + pages + " pagine (circa " + (chars / pages) + " per pagina).",
                    "Il testo per pagina è poco: alcune pagine potrebbero essere in gran parte immagini. Controlla che il testo si possa selezionare con il mouse.");
        }
        return new Check("text", "Testo leggibile", OK, "Ho estratto " + chars + " caratteri di testo" + (pages != null ? " da " + pages + " pagine." : "."), null);
    }

    private static Check garbled(String t) {
        int bad = 0;
        for (int i = 0; i < t.length(); i++) {
            char c = t.charAt(i);
            if (c == '�' || (c >= '' && c <= '')) bad++;
        }
        if (t.isEmpty()) return new Check("garbled", "Caratteri strani", OK, "Nessun testo da controllare.", null);
        double ratio = bad / (double) t.length();
        if (bad >= 20 || ratio > 0.01) {
            return new Check("garbled", "Caratteri strani", FAIL,
                    "Ci sono " + bad + " caratteri illeggibili o decorativi (simboli di font speciali) nel testo estratto.",
                    "Un ATS vedrebbe quadratini o simboli al posto di punti elenco e icone. Usa punti elenco semplici e niente icone-font.");
        }
        if (bad > 0) {
            return new Check("garbled", "Caratteri strani", WARN, "Ci sono " + bad + " caratteri illeggibili o decorativi.",
                    "Sostituisci i punti elenco e le icone speciali con simboli semplici (- o •).");
        }
        return new Check("garbled", "Caratteri strani", OK, "Nessun carattere illeggibile.", null);
    }

    private static Check spacedLetters(String t) {
        Matcher m = SINGLE_LETTERS.matcher(t);
        int runs = 0;
        String example = null;
        while (m.find()) {
            runs++;
            if (example == null) example = m.group();
        }
        if (runs >= 3) {
            return new Check("spaced", "Lettere separate", WARN,
                    "In " + runs + " punti le parole risultano spezzate in lettere singole, per esempio «" + example + "».",
                    "Succede con titoli spaziati o con alcuni modelli grafici: un ATS leggerebbe lettere sparse invece di parole. Usa titoli normali.");
        }
        return new Check("spaced", "Lettere separate", OK, "Le parole sono lette per intero.", null);
    }

    private static Check length(FileInfo f) {
        Integer p = f.pages();
        if (p == null) return new Check("pages", "Lunghezza", OK, "Per i file Word il numero di pagine non è noto al portale.", null);
        if (p > LONG_CV_PAGES) {
            return new Check("pages", "Lunghezza", WARN, "Il CV ha " + p + " pagine.",
                    "Oltre le " + LONG_CV_PAGES + " pagine chi legge tende a fermarsi: valuta di tenere le esperienze più recenti e pertinenti.");
        }
        return new Check("pages", "Lunghezza", OK, "Il CV ha " + p + (p == 1 ? " pagina." : " pagine."), null);
    }

    private static Check email(String t) {
        if (EMAIL.matcher(t).find()) return new Check("email", "Indirizzo email", OK, "Nel testo c'è un indirizzo email.", null);
        return new Check("email", "Indirizzo email", FAIL, "Nel testo estratto non c'è nessun indirizzo email.",
                "Se l'email è in un'immagine, in un'icona o in una casella di testo, l'ATS potrebbe non vederla: scrivila come testo normale in cima al CV.");
    }

    private static Check phone(String t) {
        // le date ("03/2021 - 11/2024") hanno la forma di un numero di telefono: si tolgono prima di cercarlo
        String noDates = DATE_LIKE.matcher(t).replaceAll(" ");
        Matcher m = PHONE.matcher(noDates);
        boolean found = false;
        while (m.find()) {
            if (m.group().chars().filter(Character::isDigit).count() >= 9) {
                found = true;
                break;
            }
        }
        if (found) return new Check("phone", "Telefono", OK, "Nel testo c'è un numero di telefono.", null);
        return new Check("phone", "Telefono", WARN, "Nel testo estratto non trovo un numero di telefono.",
                "Se c'è ma non è stato letto, scrivilo come testo normale vicino all'email.");
    }

    private static Check sections(String t) {
        List<String> lines = t.lines().map(CvReadability::fold).toList();
        List<String> missing = new ArrayList<>();
        List<String> found = new ArrayList<>();
        for (Section s : SECTIONS) {
            boolean has = lines.stream().anyMatch(l -> l.length() <= 45 && s.keys().stream().anyMatch(l::contains));
            (has ? found : missing).add(s.label());
        }
        if (missing.isEmpty()) {
            return new Check("sections", "Sezioni riconoscibili", OK, "Trovo i titoli: " + String.join(", ", found) + ".", null);
        }
        return new Check("sections", "Sezioni riconoscibili", WARN,
                "Non trovo un titolo per: " + String.join(", ", missing) + (found.isEmpty() ? "." : " (trovati: " + String.join(", ", found) + ")."),
                "Gli ATS e chi legge cercano titoli semplici come «Esperienza», «Formazione», «Competenze»: titoli fantasiosi o dentro immagini non vengono riconosciuti.");
    }

    private static Check dates(String t) {
        Matcher m = YEAR.matcher(t);
        int n = 0;
        while (m.find()) n++;
        if (n >= 2) return new Check("dates", "Date", OK, "Nel testo compaiono " + n + " anni.", null);
        return new Check("dates", "Date", WARN, "Nel testo compaiono " + (n == 0 ? "nessun anno" : "solo un anno") + ".",
                "Date di inizio e fine delle esperienze aiutano a ricavare gli anni di esperienza: scrivile per esteso (es. 03/2021 - 11/2024).");
    }

    /** Minuscolo e senza accenti, per confrontare i titoli delle sezioni. */
    static String fold(String s) {
        return Normalizer.normalize(s == null ? "" : s, Normalizer.Form.NFD).replaceAll("\\p{M}", "").toLowerCase(Locale.ROOT).strip();
    }
}
