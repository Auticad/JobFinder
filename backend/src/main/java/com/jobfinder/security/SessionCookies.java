package com.jobfinder.security;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseCookie;
import org.springframework.stereotype.Component;

import java.time.Duration;

/**
 * Cookie della sessione:
 * <ul>
 *   <li>{@code jf_session}: il JWT di accesso. HttpOnly (JavaScript non lo legge), SameSite=Lax, vale per tutto il sito;</li>
 *   <li>{@code jf_refresh}: il token di rinnovo. HttpOnly, SameSite=Lax e inviato solo agli indirizzi /api/auth;</li>
 *   <li>{@code XSRF-TOKEN}: valore anti-CSRF, volutamente leggibile da JavaScript (vedi {@link CsrfGuard}).</li>
 * </ul>
 * Il flag Secure (cookie solo su HTTPS) è attivo di default in produzione e spento in sviluppo.
 */
@Component
public class SessionCookies {

    public static final String SESSION = "jf_session";
    public static final String REFRESH = "jf_refresh";
    static final String REFRESH_PATH = "/api/auth";

    private static final Logger log = LoggerFactory.getLogger(SessionCookies.class);

    private final boolean secure;
    private final Duration refreshLifetime;

    public SessionCookies(@Value("${app.session.cookie-secure:}") String secureSetting,
                          @Value("${app.session.refresh-days:14}") long refreshDays,
                          Environment env) {
        boolean prod = env.acceptsProfiles(Profiles.of("prod"));
        this.secure = secureSetting == null || secureSetting.isBlank() ? prod : Boolean.parseBoolean(secureSetting.trim());
        this.refreshLifetime = Duration.ofDays(refreshDays);
        if (prod && !secure) {
            log.warn("Produzione con SESSION_COOKIE_SECURE=false: i cookie di sessione viaggiano anche su HTTP");
        }
    }

    public boolean isSecure() { return secure; }

    public void addSession(HttpServletResponse res, String jwt, long seconds) {
        add(res, base(SESSION, jwt, "/").httpOnly(true).maxAge(Duration.ofSeconds(seconds)));
    }

    public void addRefresh(HttpServletResponse res, String token, Duration lifetime) {
        add(res, base(REFRESH, token, REFRESH_PATH).httpOnly(true).maxAge(lifetime));
    }

    public void addCsrf(HttpServletResponse res, String value) {
        add(res, base(CsrfGuard.COOKIE, value, "/").httpOnly(false).maxAge(refreshLifetime));
    }

    /** Cancella i tre cookie (scadenza immediata). */
    public void clear(HttpServletResponse res) {
        add(res, base(SESSION, "", "/").httpOnly(true).maxAge(Duration.ZERO));
        add(res, base(REFRESH, "", REFRESH_PATH).httpOnly(true).maxAge(Duration.ZERO));
        add(res, base(CsrfGuard.COOKIE, "", "/").httpOnly(false).maxAge(Duration.ZERO));
    }

    public Duration refreshLifetime() { return refreshLifetime; }

    public String readSession(HttpServletRequest req) { return read(req, SESSION); }

    public String readRefresh(HttpServletRequest req) { return read(req, REFRESH); }

    private ResponseCookie.ResponseCookieBuilder base(String name, String value, String path) {
        return ResponseCookie.from(name, value).secure(secure).sameSite("Lax").path(path);
    }

    private static void add(HttpServletResponse res, ResponseCookie.ResponseCookieBuilder builder) {
        res.addHeader(HttpHeaders.SET_COOKIE, builder.build().toString());
    }

    private static String read(HttpServletRequest req, String name) {
        if (req.getCookies() == null) return null;
        for (Cookie c : req.getCookies()) {
            if (name.equals(c.getName()) && c.getValue() != null && !c.getValue().isBlank()) return c.getValue();
        }
        return null;
    }
}
