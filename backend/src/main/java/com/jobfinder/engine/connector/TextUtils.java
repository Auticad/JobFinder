package com.jobfinder.engine.connector;

import org.jsoup.Jsoup;

import java.text.Normalizer;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.Locale;

public final class TextUtils {
    private TextUtils() {}

    /** HTML -> testo semplice. */
    public static String htmlToText(String html) {
        if (html == null || html.isBlank()) return "";
        return Jsoup.parse(html).text().replace(' ', ' ').trim();
    }

    /** Estratto di al massimo maxChars caratteri, tagliato a fine parola. */
    public static String excerpt(String text, int maxChars) {
        if (text == null) return null;
        if (text.length() <= maxChars) return text;
        int cut = text.lastIndexOf(' ', maxChars);
        return text.substring(0, cut > maxChars / 2 ? cut : maxChars).trim() + "…";
    }

    /** Minuscolo e senza accenti, per i confronti. */
    public static String normalize(String s) {
        if (s == null) return "";
        String n = Normalizer.normalize(s, Normalizer.Form.NFD).replaceAll("\\p{M}", "");
        return n.toLowerCase(Locale.ROOT);
    }

    /** Annuncio da remoto riconosciuto dal testo (le fonti con API spesso non lo indicano in un campo). */
    public static boolean looksRemote(String text) {
        String t = normalize(text);
        return t.contains("full remote") || t.contains("fully remote") || t.contains("100% remote")
                || t.contains("da remoto") || t.contains("in remoto") || t.contains("lavoro remoto")
                || t.contains("remote working") || t.contains("work from home");
    }

    public static String truncate(String s, int max) {
        if (s == null) return null;
        return s.length() <= max ? s : s.substring(0, max);
    }

    public static LocalDateTime fromEpochSeconds(long seconds) {
        return LocalDateTime.ofInstant(Instant.ofEpochSecond(seconds), ZoneOffset.UTC);
    }
}
