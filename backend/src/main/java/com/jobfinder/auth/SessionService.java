package com.jobfinder.auth;

import com.jobfinder.security.CsrfGuard;
import com.jobfinder.security.JwtService;
import com.jobfinder.security.RefreshToken;
import com.jobfinder.security.RefreshTokenRepository;
import com.jobfinder.security.SessionCookies;
import com.jobfinder.user.User;
import com.jobfinder.user.UserDto;
import com.jobfinder.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.security.crypto.codec.Hex;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.UUID;

/**
 * Sessione dell'utente: JWT di accesso breve + token di rinnovo a rotazione, entrambi in cookie HttpOnly.
 * <ul>
 *   <li>Ogni rinnovo consuma il token e ne emette uno nuovo nella stessa "famiglia".</li>
 *   <li>Se un token già consumato ricompare dopo la tolleranza (10 secondi, per due schede che rinnovano insieme),
 *       si presume un furto e tutta la famiglia viene revocata.</li>
 *   <li>La sessione non si rinnova oltre app.session.max-days dal login.</li>
 * </ul>
 */
@Service
public class SessionService {

    private static final Logger log = LoggerFactory.getLogger(SessionService.class);
    /** Tolleranza per due richieste di rinnovo quasi simultanee con lo stesso token (schede del browser). */
    static final Duration REUSE_GRACE = Duration.ofSeconds(10);

    private final RefreshTokenRepository tokens;
    private final UserRepository users;
    private final JwtService jwtService;
    private final SessionCookies cookies;
    private final CsrfGuard csrf;
    private final long maxDays;
    private final SecureRandom random = new SecureRandom();

    public SessionService(RefreshTokenRepository tokens, UserRepository users, JwtService jwtService,
                          SessionCookies cookies, CsrfGuard csrf,
                          @Value("${app.session.max-days:30}") long maxDays) {
        this.tokens = tokens;
        this.users = users;
        this.jwtService = jwtService;
        this.cookies = cookies;
        this.csrf = csrf;
        this.maxDays = maxDays;
    }

    /** Apre una nuova sessione (login, cambio password): imposta i cookie e restituisce la risposta classica. */
    @Transactional
    public LoginResponse start(User user, HttpServletResponse res) {
        String jwt = issue(user, UUID.randomUUID().toString(), LocalDateTime.now(), res);
        return new LoginResponse(jwt, "Bearer", jwtService.getExpirationSeconds(), UserDto.from(user));
    }

    /** Esito di un rinnovo: riuscito, token non valido (cookie cancellati) o valore CSRF mancante/errato. */
    public record RefreshResult(Outcome outcome, User user) {
        public enum Outcome { OK, INVALID, CSRF }
    }

    /**
     * Rinnova la sessione con il token di rinnovo del cookie. Richiede anche il valore CSRF dell'utente a cui il
     * token appartiene; un valore sbagliato non consuma il token. Se il token non è valido cancella i cookie.
     */
    @Transactional
    public RefreshResult refresh(HttpServletRequest req, HttpServletResponse res) {
        RefreshResult result = tryRefresh(req, res);
        if (result.outcome() == RefreshResult.Outcome.INVALID) cookies.clear(res);
        return result;
    }

    private RefreshResult tryRefresh(HttpServletRequest req, HttpServletResponse res) {
        RefreshResult invalid = new RefreshResult(RefreshResult.Outcome.INVALID, null);
        String raw = cookies.readRefresh(req);
        if (raw == null) return invalid;
        RefreshToken token = tokens.findByTokenHash(hash(raw)).orElse(null);
        LocalDateTime now = LocalDateTime.now();
        if (token == null || token.getRevokedAt() != null || token.getExpiresAt().isBefore(now)) return invalid;
        User user = users.findById(token.getUserId()).orElse(null);
        if (user == null || !user.isEnabled()) return invalid;
        if (!csrf.valid(req, user.getUsername())) return new RefreshResult(RefreshResult.Outcome.CSRF, null);

        if (token.getFamilyStartedAt().plusDays(maxDays).isBefore(now)) {
            tokens.revokeFamily(token.getFamilyId(), now);
            return invalid;
        }
        if (token.getUsedAt() != null && token.getUsedAt().plus(REUSE_GRACE).isBefore(now)) {
            log.warn("Token di rinnovo già usato presentato di nuovo (utente {}): sessione revocata", token.getUserId());
            tokens.revokeFamily(token.getFamilyId(), now);
            return invalid;
        }
        if (user.getPasswordChangedAt() != null && token.getCreatedAt().isBefore(user.getPasswordChangedAt())) {
            tokens.revokeFamily(token.getFamilyId(), now);
            return invalid;
        }
        if (token.getUsedAt() == null) {
            token.setUsedAt(now);
            tokens.save(token);
        }
        issue(user, token.getFamilyId(), token.getFamilyStartedAt(), res);
        return new RefreshResult(RefreshResult.Outcome.OK, user);
    }

    /** Chiude la sessione corrente: revoca la famiglia del token di rinnovo e cancella i cookie. */
    @Transactional
    public void end(HttpServletRequest req, HttpServletResponse res) {
        String raw = cookies.readRefresh(req);
        if (raw != null) {
            tokens.findByTokenHash(hash(raw)).ifPresent(t -> tokens.revokeFamily(t.getFamilyId(), LocalDateTime.now()));
        }
        cookies.clear(res);
    }

    /** Chiude tutte le sessioni di un utente (password cambiata o reimpostata, account disattivato). */
    @Transactional
    public void revokeAll(Long userId) {
        tokens.revokeAllForUser(userId, LocalDateTime.now());
    }

    @Scheduled(cron = "${app.session.cleanup-cron:0 15 4 * * *}")
    @Transactional
    public void deleteExpired() {
        int n = tokens.deleteExpiredBefore(LocalDateTime.now().minusDays(1));
        if (n > 0) log.info("Rimossi {} token di rinnovo scaduti", n);
    }

    private String issue(User user, String family, LocalDateTime familyStart, HttpServletResponse res) {
        LocalDateTime now = LocalDateTime.now();
        LocalDateTime byLifetime = now.plus(cookies.refreshLifetime());
        LocalDateTime byCap = familyStart.plusDays(maxDays);
        LocalDateTime expires = byLifetime.isBefore(byCap) ? byLifetime : byCap;

        byte[] bytes = new byte[32];
        random.nextBytes(bytes);
        String raw = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        tokens.save(new RefreshToken(user.getId(), family, hash(raw), familyStart, expires));

        String jwt = jwtService.generateToken(user.getUsername(), user.getRole().name());
        cookies.addSession(res, jwt, jwtService.getExpirationSeconds());
        cookies.addRefresh(res, raw, Duration.between(now, expires));
        cookies.addCsrf(res, csrf.newToken(user.getUsername()));
        return jwt;
    }

    static String hash(String raw) {
        try {
            return new String(Hex.encode(MessageDigest.getInstance("SHA-256").digest(raw.getBytes(StandardCharsets.UTF_8))));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
