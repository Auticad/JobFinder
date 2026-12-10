package com.jobfinder.evaluation;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Ricerca di termini in un testo, a parole intere e senza distinguere maiuscole né accenti.
 * <p>
 * Il testo diventa una sequenza di "parole" (lettere, cifre e i simboli {@code + # .} che servono a scrivere C++, C#,
 * Node.js); un termine di più parole ("Power BI", "CI/CD") deve comparire come sequenza consecutiva. Niente
 * corrispondenze parziali: "java" non si trova dentro "javascript". È un confronto di forma, non di significato:
 * non riconosce sinonimi che il termine non elenca, né il livello di conoscenza.
 */
public final class TermMatcher {

    /** Una parola normalizzata e la sua posizione nel testo originale. */
    public record Token(String text, int start, int end) {}

    /** Il brano del testo originale in cui il termine è stato trovato. */
    public record Hit(String term, String snippet) {}

    private final String source;
    private final List<Token> tokens;

    public TermMatcher(String source) {
        this.source = source == null ? "" : source;
        this.tokens = tokenize(this.source);
    }

    public static List<Token> tokenize(String text) {
        List<Token> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        int start = -1;
        int n = text.length();
        for (int i = 0; i <= n; i++) {
            String folded = i < n ? fold(text.charAt(i)) : "";
            boolean part = !folded.isEmpty();
            if (part) {
                if (cur.length() == 0) start = i;
                cur.append(folded);
            }
            if (!part || i == n) {
                if (cur.length() > 0) {
                    add(out, cur.toString(), start, i);
                    cur.setLength(0);
                }
            }
        }
        return out;
    }

    /** Carattere ripiegato (minuscolo, senza accento) se fa parte di una parola, altrimenti stringa vuota. */
    private static String fold(char c) {
        if (c >= 'a' && c <= 'z' || c >= 'A' && c <= 'Z' || c >= '0' && c <= '9' || c == '+' || c == '#' || c == '.') {
            return String.valueOf(c).toLowerCase(Locale.ROOT);
        }
        if (c < 128) return "";
        String d = Normalizer.normalize(String.valueOf(c), Normalizer.Form.NFD);
        StringBuilder sb = new StringBuilder();
        for (int k = 0; k < d.length(); k++) {
            char x = d.charAt(k);
            if (x >= 'a' && x <= 'z' || x >= 'A' && x <= 'Z') sb.append(Character.toLowerCase(x));
        }
        return sb.toString();
    }

    private static void add(List<Token> out, String raw, int start, int end) {
        int a = 0;
        int b = raw.length();
        while (a < b && raw.charAt(a) == '.') a++;
        while (b > a && raw.charAt(b - 1) == '.') b--;
        if (a >= b) return;
        String t = raw.substring(a, b);
        if (t.chars().allMatch(ch -> ch == '+' || ch == '#')) return;   // simboli isolati: nessun significato
        out.add(new Token(t, start, end));
    }

    /** Le parole del testo, normalizzate (senza ripetizioni). */
    public java.util.Set<String> words() {
        java.util.Set<String> out = new java.util.HashSet<>();
        for (Token t : tokens) out.add(t.text());
        return out;
    }

    /** Posizioni (nell'elenco delle parole) di ogni parola: costruito alla prima ricerca, così cercare molti termini è veloce. */
    private java.util.Map<String, List<Integer>> index;

    private java.util.Map<String, List<Integer>> index() {
        if (index == null) {
            index = new java.util.HashMap<>();
            for (int i = 0; i < tokens.size(); i++) index.computeIfAbsent(tokens.get(i).text(), k -> new ArrayList<>()).add(i);
        }
        return index;
    }

    /** Il primo punto in cui compare il termine, o vuoto. */
    public Optional<Hit> find(String term) {
        List<Token> t = tokenize(term == null ? "" : term);
        if (t.isEmpty() || tokens.size() < t.size()) return Optional.empty();
        List<Integer> starts = index().get(t.get(0).text());
        if (starts == null) return Optional.empty();
        for (int i : starts) {
            if (i + t.size() > tokens.size()) break;
            boolean ok = true;
            for (int k = 1; k < t.size(); k++) {
                if (!tokens.get(i + k).text().equals(t.get(k).text())) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return Optional.of(new Hit(term.strip(), snippet(tokens.get(i).start(), tokens.get(i + t.size() - 1).end())));
            }
        }
        return Optional.empty();
    }

    /** Il primo termine della lista che compare nel testo. */
    public Optional<Hit> findAny(List<String> terms) {
        for (String term : terms) {
            Optional<Hit> h = find(term);
            if (h.isPresent()) return h;
        }
        return Optional.empty();
    }

    /** True se tutte le parole del brano compaiono, di seguito, nel testo (per controllare le citazioni dell'annuncio). */
    public boolean containsPhrase(String phrase) {
        List<Token> t = tokenize(phrase == null ? "" : phrase);
        if (t.size() < 2) return false;
        return find(phrase).isPresent();
    }

    private String snippet(int start, int end) {
        int a = Math.max(0, start - 50);
        int b = Math.min(source.length(), end + 70);
        String s = source.substring(a, b).replaceAll("\\s+", " ").strip();
        return (a > 0 ? "…" : "") + s + (b < source.length() ? "…" : "");
    }
}
