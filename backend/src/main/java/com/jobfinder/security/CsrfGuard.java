package com.jobfinder.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.stereotype.Component;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.Set;

/**
 * Protezione CSRF a "doppio invio firmato": il server consegna un valore in un cookie leggibile da JavaScript
 * (XSRF-TOKEN) e pretende che le richieste che modificano dati lo ripetano nell'intestazione X-XSRF-TOKEN.
 * Un sito esterno può far partire la richiesta con i cookie dell'utente, ma non può leggere il cookie per
 * ricopiarne il valore.
 * <p>
 * Il valore è {@code casuale.firma}, dove la firma è un HMAC (chiave derivata da JWT_SECRET) calcolato su
 * username e valore casuale: chi riuscisse a scrivere cookie per conto del sito (per esempio da un sottodominio
 * vulnerabile) non potrebbe fabbricare un valore valido per un altro utente, e quello preso dal proprio
 * account non vale per la sessione della vittima. È la variante raccomandata da OWASP rispetto al doppio invio semplice.
 * Vale solo per le richieste autenticate dal cookie di sessione: chi usa "Authorization: Bearer" non ha
 * credenziali implicite e non ha bisogno del valore.
 */
@Component
public class CsrfGuard {

    public static final String COOKIE = "XSRF-TOKEN";
    public static final String HEADER = "X-XSRF-TOKEN";
    private static final Set<String> SAFE_METHODS = Set.of("GET", "HEAD", "OPTIONS", "TRACE");
    private static final String MAC = "HmacSHA256";

    private final SecureRandom random = new SecureRandom();
    private final SecretKeySpec key;

    public CsrfGuard(JwtProperties jwt) {
        try {
            byte[] material = MessageDigest.getInstance("SHA-256")
                    .digest((jwt.secret() + "|csrf-v1").getBytes(StandardCharsets.UTF_8));
            this.key = new SecretKeySpec(material, MAC);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    public boolean isUnsafe(HttpServletRequest request) {
        return !SAFE_METHODS.contains(request.getMethod().toUpperCase());
    }

    /**
     * Cookie e intestazione devono esistere ed essere uguali (confronto a tempo costante) e la firma deve
     * corrispondere all'utente della sessione.
     */
    public boolean valid(HttpServletRequest request, String username) {
        String header = request.getHeader(HEADER);
        String cookie = cookieValue(request);
        if (header == null || header.isBlank() || cookie == null || cookie.isBlank() || username == null) return false;
        if (!MessageDigest.isEqual(header.getBytes(StandardCharsets.UTF_8), cookie.getBytes(StandardCharsets.UTF_8))) {
            return false;
        }
        int dot = cookie.indexOf('.');
        if (dot <= 0 || dot == cookie.length() - 1) return false;
        String expected = sign(username, cookie.substring(0, dot));
        return MessageDigest.isEqual(expected.getBytes(StandardCharsets.UTF_8),
                cookie.substring(dot + 1).getBytes(StandardCharsets.UTF_8));
    }

    /** Nuovo valore per l'utente: parte casuale + firma. */
    public String newToken(String username) {
        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String value = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        return value + "." + sign(username, value);
    }

    private String sign(String username, String value) {
        try {
            Mac mac = Mac.getInstance(MAC);
            mac.init(key);
            return Base64.getUrlEncoder().withoutPadding()
                    .encodeToString(mac.doFinal((username + "|" + value).getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static String cookieValue(HttpServletRequest request) {
        if (request.getCookies() == null) return null;
        for (Cookie c : request.getCookies()) {
            if (COOKIE.equals(c.getName())) return c.getValue();
        }
        return null;
    }
}
