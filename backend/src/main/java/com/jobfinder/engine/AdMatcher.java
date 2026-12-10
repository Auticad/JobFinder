package com.jobfinder.engine;

import com.jobfinder.engine.connector.AdContract;
import com.jobfinder.engine.connector.FetchedAd;
import com.jobfinder.robot.RemoteOption;

import java.util.Collection;
import java.util.Set;
import java.util.regex.Pattern;

import static com.jobfinder.engine.connector.TextUtils.normalize;

/** Decide se un annuncio rispetta i criteri di un robot. */
public final class AdMatcher {

    /** Località "da remoto" compatibili con qualunque paese europeo. */
    private static final Set<String> REMOTE_WIDE = Set.of(
            "worldwide", "anywhere", "global", "globally", "europe", "european", "eu", "emea", "remote", "ovunque");

    private AdMatcher() {}

    public static boolean matches(SearchCriteria c, FetchedAd ad) {
        String title = normalize(ad.title());
        return keywordsOk(c, title, ad)
                && excludedOk(c, title)
                && remoteOk(c, ad)
                && locationOk(c, ad)
                && contractOk(c, ad);
    }

    /** Almeno una parola chiave nel titolo e tutte presenti tra titolo, tag e descrizione. */
    static boolean keywordsOk(SearchCriteria c, String title, FetchedAd ad) {
        if (c.keywordTokens().isEmpty()) return true;
        String all = title + " " + normalize(String.join(" ", ad.tags())) + " " + normalize(ad.descriptionText());
        boolean inTitle = false;
        for (String token : c.keywordTokens()) {
            if (!containsWord(all, token, true)) return false;
            if (containsWord(title, token, true)) inTitle = true;
        }
        return inTitle;
    }

    static boolean excludedOk(SearchCriteria c, String title) {
        for (String phrase : c.excludedPhrases()) {
            if (containsWord(title, phrase, true)) return false;
        }
        return true;
    }

    static boolean remoteOk(SearchCriteria c, FetchedAd ad) {
        return switch (c.remoteOption()) {
            case REMOTE_ONLY -> ad.remote();
            case NO_REMOTE -> !ad.remote();
            case ANY -> true;
        };
    }

    static boolean locationOk(SearchCriteria c, FetchedAd ad) {
        if (!c.hasLocation()) return true;
        String loc = normalize(ad.location());

        if (ad.remote() && c.remoteOption() != RemoteOption.NO_REMOTE) {
            if (loc.isBlank()) return true;
            return containsAny(loc, REMOTE_WIDE) || containsAny(loc, c.countryNames());
        }

        if (!c.placeLevelBelowCountry()) {
            if (ad.countryCode() != null) return ad.countryCode().equals(c.countryCode());
            return containsAny(loc, c.countryNames()) || containsAny(loc, c.placeNames());
        }
        if (ad.countryCode() != null && c.countryCode() != null && !ad.countryCode().equals(c.countryCode())) {
            return false;
        }
        return containsAny(loc, c.placeNames());
    }

    /** Esclude solo i casi chiaramente incompatibili; se la fonte non indica il contratto l'annuncio resta. */
    static boolean contractOk(SearchCriteria c, FetchedAd ad) {
        if (c.contractType() == null || ad.contract() == null) return true;
        AdContract a = ad.contract();
        return switch (c.contractType()) {
            case INTERNSHIP -> a != AdContract.FREELANCE && a != AdContract.PERMANENT;
            case FREELANCE -> a != AdContract.INTERNSHIP && a != AdContract.PERMANENT;
            case PERMANENT, FIXED_TERM, APPRENTICESHIP -> a != AdContract.FREELANCE && a != AdContract.INTERNSHIP;
        };
    }

    private static boolean containsAny(String text, Collection<String> words) {
        for (String w : words) {
            if (containsWord(text, w, false)) return true;
        }
        return false;
    }

    /** Cerca la parola intera (es. "java" non trova "javascript"); opzionalmente accetta il plurale inglese. */
    static boolean containsWord(String text, String word, boolean allowPlural) {
        if (word.isBlank() || text.isBlank()) return false;
        String regex = "(?<![\\p{L}\\p{N}])" + Pattern.quote(word) + (allowPlural ? "s?" : "") + "(?![\\p{L}\\p{N}])";
        return Pattern.compile(regex).matcher(text).find();
    }
}
