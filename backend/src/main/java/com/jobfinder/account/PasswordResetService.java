package com.jobfinder.account;

import com.jobfinder.common.ApiException;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.Base64;
import java.util.HexFormat;

/**
 * "Password dimenticata": link monouso via email, valido {@value #VALID_MINUTES} minuti.
 * Nel database si salva solo l'impronta SHA-256 del codice; la risposta è sempre la stessa, così non si
 * può scoprire quali email sono registrate.
 */
@Service
public class PasswordResetService {

    static final int VALID_MINUTES = 60;
    private static final int MAX_PER_HOUR = 3;
    private static final Logger log = LoggerFactory.getLogger(PasswordResetService.class);
    private static final SecureRandom RANDOM = new SecureRandom();

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final AccountMails mails;
    private final PasswordEncoder encoder;

    public PasswordResetService(UserRepository users, JdbcTemplate jdbc, AccountMails mails, PasswordEncoder encoder) {
        this.users = users;
        this.jdbc = jdbc;
        this.mails = mails;
        this.encoder = encoder;
    }

    public void request(String login) {
        if (login == null || login.isBlank()) return;
        User u = users.findByUsernameIgnoreCaseOrEmailIgnoreCase(login.trim(), login.trim()).orElse(null);
        if (u == null || !u.isEnabled()) {
            log.info("Recupero password richiesto per un utente inesistente o disattivato");
            return;
        }
        Integer recent = jdbc.queryForObject("""
                SELECT COUNT(*) FROM password_reset_tokens WHERE user_id = ? AND created_at > NOW() - INTERVAL '1 hour'
                """, Integer.class, u.getId());
        if (recent != null && recent >= MAX_PER_HOUR) {
            log.warn("Troppe richieste di recupero per {}", u.getUsername());
            return;
        }
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String token = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        jdbc.update("""
                INSERT INTO password_reset_tokens (user_id, token_hash, expires_at)
                VALUES (?, ?, NOW() + make_interval(mins => ?))
                """, u.getId(), sha256(token), VALID_MINUTES);
        try {
            mails.recovery(u, token, VALID_MINUTES);
        } catch (Exception e) {
            log.warn("Email di recupero per {} non inviata: {}", u.getUsername(), e.getMessage());
        }
    }

    /** Controlla il link senza usarlo (per mostrare subito un errore nella pagina). */
    public String check(String token) {
        long userId = validUserId(token);
        return users.findById(userId).map(User::getUsername).orElseThrow(this::invalid);
    }

    @Transactional
    public void reset(String token, String newPassword) {
        long userId = validUserId(token);
        User u = users.findById(userId).filter(User::isEnabled).orElseThrow(this::invalid);
        PasswordPolicy.check(newPassword, u.getUsername());
        u.changePassword(encoder.encode(newPassword), false);
        users.save(u);
        // tutti i link ancora aperti di questo utente diventano inutilizzabili
        jdbc.update("UPDATE password_reset_tokens SET used_at = NOW() WHERE user_id = ? AND used_at IS NULL", userId);
        log.info("Password di {} reimpostata con il link di recupero", u.getUsername());
    }

    private long validUserId(String token) {
        if (token == null || token.isBlank()) throw invalid();
        try {
            Long id = jdbc.queryForObject("""
                    SELECT user_id FROM password_reset_tokens
                    WHERE token_hash = ? AND used_at IS NULL AND expires_at > NOW()
                    """, Long.class, sha256(token.trim()));
            if (id == null) throw invalid();
            return id;
        } catch (EmptyResultDataAccessException e) {
            throw invalid();
        }
    }

    private ApiException invalid() {
        return ApiException.badRequest("Il link non è valido o è scaduto: chiedine uno nuovo");
    }

    static String sha256(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }
}
