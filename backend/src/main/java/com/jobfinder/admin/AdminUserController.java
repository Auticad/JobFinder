package com.jobfinder.admin;

import com.jobfinder.account.AccountMails;
import com.jobfinder.account.PasswordPolicy;
import com.jobfinder.common.ApiException;
import com.jobfinder.mail.MailService;
import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Locale;

/**
 * Gestione utenti (solo admin). Non c'è registrazione pubblica: l'admin crea l'utente con una password
 * temporanea, che l'utente deve cambiare al primo accesso. La password temporanea viene mostrata una sola volta
 * e, se richiesto, inviata per email.
 */
@RestController
@RequestMapping("/api/admin/users")
public class AdminUserController {

    public record AdminUserDto(Long id, String username, String email, String firstName, String lastName,
                               String role, boolean enabled, boolean mustChangePassword,
                               LocalDateTime createdAt, LocalDateTime lastLoginAt, int robots, int activeRobots) {}

    public record CreateUserRequest(
            @NotBlank(message = "Lo username è obbligatorio")
            @Size(min = 3, max = 50, message = "Lo username deve avere da 3 a 50 caratteri")
            @Pattern(regexp = "[A-Za-z0-9._-]+", message = "Lo username può contenere solo lettere, numeri, punto, trattino e trattino basso")
            String username,
            @NotBlank(message = "L'email è obbligatoria") @Email(message = "Email non valida") @Size(max = 255) String email,
            @Size(max = 100) String firstName,
            @Size(max = 100) String lastName,
            String role,
            boolean sendEmail) {}

    public record UpdateUserRequest(
            @NotBlank(message = "L'email è obbligatoria") @Email(message = "Email non valida") @Size(max = 255) String email,
            @Size(max = 100) String firstName,
            @Size(max = 100) String lastName,
            @NotBlank String role,
            boolean enabled) {}

    public record ResetRequest(boolean sendEmail) {}

    /** Risposta a creazione e reset: la password temporanea compare solo qui. */
    public record TemporaryPasswordResponse(AdminUserDto user, String temporaryPassword,
                                            boolean emailSent, boolean emailSimulated, String emailError) {}

    private static final Logger log = LoggerFactory.getLogger(AdminUserController.class);

    private final UserRepository users;
    private final JdbcTemplate jdbc;
    private final PasswordEncoder encoder;
    private final AccountMails mails;

    public AdminUserController(UserRepository users, JdbcTemplate jdbc, PasswordEncoder encoder, AccountMails mails) {
        this.users = users;
        this.jdbc = jdbc;
        this.encoder = encoder;
        this.mails = mails;
    }

    @GetMapping
    public List<AdminUserDto> list() {
        return jdbc.query("""
                SELECT u.id, u.username, u.email, u.first_name, u.last_name, u.role, u.enabled,
                       u.must_change_password, u.created_at, u.last_login_at,
                       (SELECT COUNT(*) FROM search_robots r WHERE r.user_id = u.id) AS robots,
                       (SELECT COUNT(*) FROM search_robots r WHERE r.user_id = u.id AND r.active) AS active_robots
                FROM users u ORDER BY u.role, LOWER(u.username)
                """, (rs, i) -> new AdminUserDto(
                rs.getLong("id"), rs.getString("username"), rs.getString("email"),
                rs.getString("first_name"), rs.getString("last_name"), rs.getString("role"),
                rs.getBoolean("enabled"), rs.getBoolean("must_change_password"),
                ts(rs.getTimestamp("created_at")), ts(rs.getTimestamp("last_login_at")),
                rs.getInt("robots"), rs.getInt("active_robots")));
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    @Transactional
    public TemporaryPasswordResponse create(@Valid @RequestBody CreateUserRequest req) {
        String username = req.username().trim();
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        if (users.findByUsernameIgnoreCaseOrEmailIgnoreCase(username, username).isPresent()) {
            throw ApiException.badRequest("Esiste già un utente con questo username");
        }
        if (users.findByUsernameIgnoreCaseOrEmailIgnoreCase(email, email).isPresent()) {
            throw ApiException.badRequest("Questa email è già usata da un altro utente");
        }
        User u = new User();
        u.setUsername(username);
        u.setEmail(email);
        u.setFirstName(blankToNull(req.firstName()));
        u.setLastName(blankToNull(req.lastName()));
        u.setRole(role(req.role() == null ? "USER" : req.role()));
        String temp = PasswordPolicy.temporary();
        u.changePassword(encoder.encode(temp), true);
        u = users.saveAndFlush(u);
        log.info("Creato l'utente {} ({})", u.getUsername(), u.getRole());
        return withPassword(u, temp, req.sendEmail(), true);
    }

    @PutMapping("/{id}")
    @Transactional
    public AdminUserDto update(@PathVariable long id, @Valid @RequestBody UpdateUserRequest req, Authentication auth) {
        User u = find(id);
        Role newRole = role(req.role());
        boolean self = u.getUsername().equals(auth.getName());
        if (self && !req.enabled()) throw ApiException.badRequest("Non puoi disattivare il tuo utente");
        if (self && newRole != Role.ADMIN) throw ApiException.badRequest("Non puoi togliere a te stesso il ruolo di amministratore");
        boolean losesAdmin = u.getRole() == Role.ADMIN && u.isEnabled() && (newRole != Role.ADMIN || !req.enabled());
        if (losesAdmin && activeAdmins() <= 1) {
            throw ApiException.badRequest("Deve restare almeno un amministratore attivo");
        }
        String email = req.email().trim().toLowerCase(Locale.ROOT);
        users.findByUsernameIgnoreCaseOrEmailIgnoreCase(email, email)
                .filter(other -> !other.getId().equals(u.getId()))
                .ifPresent(other -> { throw ApiException.badRequest("Questa email è già usata da un altro utente"); });
        boolean disabling = u.isEnabled() && !req.enabled();
        u.setEmail(email);
        u.setFirstName(blankToNull(req.firstName()));
        u.setLastName(blankToNull(req.lastName()));
        u.setRole(newRole);
        u.setEnabled(req.enabled());
        u.touch();
        users.saveAndFlush(u);
        if (disabling) {
            // i robot di un utente disattivato non girano più finché non viene riattivato
            int paused = jdbc.update("UPDATE search_robots SET active = FALSE, updated_at = NOW() WHERE user_id = ? AND active", id);
            log.info("Utente {} disattivato: {} robot messi in pausa", u.getUsername(), paused);
        }
        return dto(id);
    }

    @PostMapping("/{id}/reset-password")
    @Transactional
    public TemporaryPasswordResponse resetPassword(@PathVariable long id, @RequestBody(required = false) ResetRequest req) {
        User u = find(id);
        String temp = PasswordPolicy.temporary();
        u.changePassword(encoder.encode(temp), true);
        users.saveAndFlush(u);
        log.info("Password di {} reimpostata dall'amministratore", u.getUsername());
        return withPassword(u, temp, req != null && req.sendEmail(), false);
    }

    private TemporaryPasswordResponse withPassword(User u, String temp, boolean sendEmail, boolean welcome) {
        boolean sent = false, simulated = false;
        String error = null;
        if (sendEmail) {
            try {
                MailService.SendResult r = welcome ? mails.welcome(u, temp) : mails.passwordReset(u, temp);
                sent = true;
                simulated = r.simulated();
            } catch (Exception e) {
                error = e.getMessage();
                log.warn("Email per {} non inviata: {}", u.getUsername(), e.getMessage());
            }
        }
        return new TemporaryPasswordResponse(dto(u.getId()), temp, sent, simulated, error);
    }

    private int activeAdmins() {
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM users WHERE role = 'ADMIN' AND enabled", Integer.class);
        return n == null ? 0 : n;
    }

    private AdminUserDto dto(long id) {
        return list().stream().filter(d -> d.id() == id).findFirst().orElseThrow();
    }

    private User find(long id) {
        return users.findById(id).orElseThrow(() -> ApiException.notFound("Utente non trovato"));
    }

    private static Role role(String r) {
        try {
            return Role.valueOf(r.trim().toUpperCase(Locale.ROOT));
        } catch (Exception e) {
            throw ApiException.badRequest("Ruolo non valido");
        }
    }

    private static LocalDateTime ts(Timestamp t) {
        return t == null ? null : t.toLocalDateTime();
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
