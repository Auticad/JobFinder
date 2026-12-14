package com.jobfinder.mail;

import com.jobfinder.common.ApiException;
import com.jobfinder.settings.SettingsService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.Size;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

/**
 * Impostazioni Email / SMTP (solo admin, vedi SecurityConfig). Campi vuoti = simulazione con Mailpit.
 * La password è salvata cifrata e non viene mai restituita: se ne vedono solo le ultime 4 cifre.
 */
@RestController
@RequestMapping("/api/admin/settings/smtp")
public class AdminMailController {

    public record SmtpSettings(String host, Integer port, String username, boolean passwordSet, String passwordMasked,
                               String from, String security, boolean simulated) {}

    /** password: null = invariata, "" = cancella. host vuoto = torna alla simulazione (cancella tutto). */
    public record SmtpUpdate(@Size(max = 255) String host,
                             @Min(1) @Max(65535) Integer port,
                             @Size(max = 255) String username,
                             @Size(max = 500) String password,
                             @Size(max = 255) String from,
                             String security) {}

    public record TestRequest(@Email(message = "Indirizzo email non valido") String to) {}

    public record TestResult(boolean ok, String message) {}

    private final SettingsService settings;
    private final MailService mail;
    private final JdbcTemplate jdbc;

    public AdminMailController(SettingsService settings, MailService mail, JdbcTemplate jdbc) {
        this.settings = settings;
        this.mail = mail;
        this.jdbc = jdbc;
    }

    @GetMapping
    public SmtpSettings get() {
        var port = settings.get(SettingsService.SMTP_PORT).map(Integer::valueOf).orElse(null);
        return new SmtpSettings(
                settings.get(SettingsService.SMTP_HOST).orElse(""),
                port,
                settings.get(SettingsService.SMTP_USERNAME).orElse(""),
                settings.isSet(SettingsService.SMTP_PASSWORD),
                settings.masked(SettingsService.SMTP_PASSWORD).orElse(null),
                settings.get(SettingsService.SMTP_FROM).orElse(""),
                settings.get(SettingsService.SMTP_SECURITY).orElse("STARTTLS"),
                mail.isSimulated());
    }

    @PutMapping
    public SmtpSettings update(Authentication auth, @Valid @RequestBody SmtpUpdate u) {
        String who = auth.getName();
        if (u.host() == null || u.host().isBlank()) {
            for (String k : new String[]{SettingsService.SMTP_HOST, SettingsService.SMTP_PORT, SettingsService.SMTP_USERNAME,
                    SettingsService.SMTP_PASSWORD, SettingsService.SMTP_FROM, SettingsService.SMTP_SECURITY}) {
                settings.set(k, null, false, who);
            }
            return get();
        }
        if (u.host().trim().contains(" ")) throw ApiException.badRequest("Host SMTP non valido");
        if (u.from() != null && !u.from().isBlank()) {
            try {
                jakarta.mail.internet.InternetAddress.parse(u.from().trim(), true);
            } catch (Exception e) {
                throw ApiException.badRequest("Mittente non valido: usa \"nome@dominio.it\" o \"Nome <nome@dominio.it>\"");
            }
        }
        settings.set(SettingsService.SMTP_HOST, u.host(), false, who);
        settings.set(SettingsService.SMTP_PORT, u.port() == null ? null : u.port().toString(), false, who);
        settings.set(SettingsService.SMTP_USERNAME, u.username(), false, who);
        if (u.password() != null) settings.set(SettingsService.SMTP_PASSWORD, u.password(), true, who);
        settings.set(SettingsService.SMTP_FROM, u.from(), false, who);
        settings.set(SettingsService.SMTP_SECURITY, MailService.security(u.security() == null ? "STARTTLS" : u.security()).name(), false, who);
        return get();
    }

    /** Invia un'email di prova (di default all'indirizzo dell'admin). */
    @PostMapping("/test")
    public TestResult test(Authentication auth, @Valid @RequestBody(required = false) TestRequest body) {
        String to = body != null && body.to() != null && !body.to().isBlank() ? body.to().trim()
                : jdbc.queryForObject("SELECT email FROM users WHERE username = ?", String.class, auth.getName());
        String html = "<p>Questa è un'email di prova inviata dalle Impostazioni di JobFinder.</p>"
                + "<p>Se la leggi, l'invio delle email funziona.</p>";
        try {
            var r = mail.send(to, "JobFinder: email di prova", html,
                    "Questa è un'email di prova inviata dalle Impostazioni di JobFinder.");
            return new TestResult(true, r.simulated()
                    ? "Email di prova consegnata a Mailpit (simulazione): aprila su http://localhost:8025"
                    : "Email di prova inviata a " + to + " tramite " + r.server());
        } catch (MailException e) {
            return new TestResult(false, e.getMessage());
        }
    }
}
