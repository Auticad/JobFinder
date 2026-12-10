package com.jobfinder.candidate;

/** Pulizia del testo che arriva da file o moduli: caratteri di controllo e invisibili, spazi e righe vuote. */
public final class TextCleaner {

    private TextCleaner() {}

    /** Toglie i caratteri di controllo (tranne a capo e tabulazione) e quelli invisibili di formato (zero-width, bidi). */
    public static String strip(String s) {
        if (s == null) return "";
        StringBuilder sb = new StringBuilder(s.length());
        s.codePoints().forEach(cp -> {
            if (cp == '\n' || cp == '\t') {
                sb.appendCodePoint(cp);
            } else if (cp == '\r') {
                sb.append('\n');
            } else if (cp == 0xA0 || cp == 0x2007 || cp == 0x202F) {
                sb.append(' ');
            } else if (Character.isISOControl(cp) || Character.getType(cp) == Character.FORMAT
                    || Character.getType(cp) == Character.PRIVATE_USE || Character.getType(cp) == Character.UNASSIGNED
                    || Character.isSurrogate((char) cp) && cp < 0x10000) {
                // scartato
            } else {
                sb.appendCodePoint(cp);
            }
        });
        return sb.toString();
    }

    /** Testo di un documento: righe senza spazi ai bordi, al massimo una riga vuota di seguito. */
    public static String document(String raw) {
        String[] lines = strip(raw).split("\n", -1);
        StringBuilder out = new StringBuilder();
        int blank = 0;
        for (String line : lines) {
            String t = line.replace('\t', ' ').replaceAll(" {2,}", " ").strip();
            if (t.isEmpty()) {
                if (out.length() > 0 && ++blank <= 1) out.append('\n');
            } else {
                blank = 0;
                out.append(t).append('\n');
            }
        }
        return out.toString().strip();
    }

    /** Testo di un campo del profilo: su una riga sola, spazi normalizzati. */
    public static String line(String raw) {
        return strip(raw).replaceAll("\\s+", " ").strip();
    }

    /** Testo libero di un campo del profilo: si conservano gli a capo. */
    public static String multiline(String raw) {
        String[] lines = strip(raw).split("\n", -1);
        StringBuilder out = new StringBuilder();
        for (String l : lines) out.append(l.replace('\t', ' ').stripTrailing()).append('\n');
        return out.toString().replaceAll("\n{3,}", "\n\n").strip();
    }
}
