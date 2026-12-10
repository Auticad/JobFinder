package com.jobfinder.config;

import com.jobfinder.account.PasswordPolicy;
import com.jobfinder.common.ApiException;
import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.ApplicationArguments;
import org.springframework.boot.ApplicationRunner;
import org.springframework.core.env.Environment;
import org.springframework.core.env.Profiles;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;

import java.util.regex.Pattern;

/**
 * Crea il primo amministratore all'avvio, solo se nel database non ce n'è nessuno.
 * Le credenziali non stanno più nelle migrazioni (che sono pubbliche): arrivano dalle variabili d'ambiente
 * {@code ADMIN_USERNAME}, {@code ADMIN_EMAIL} e {@code ADMIN_PASSWORD}.
 * <ul>
 *   <li><b>produzione</b> ({@code prod}): {@code ADMIN_PASSWORD} è obbligatoria (almeno 12 caratteri), altrimenti
 *       il backend non parte;</li>
 *   <li><b>sviluppo</b>: senza {@code ADMIN_PASSWORD} viene generata una password casuale, scritta una sola
 *       volta nel log di avvio.</li>
 * </ul>
 * Per default la password va cambiata al primo accesso ({@code ADMIN_MUST_CHANGE_PASSWORD=false} per evitarlo).
 */
@Component
public class AdminBootstrap implements ApplicationRunner {

    private static final Logger log = LoggerFactory.getLogger(AdminBootstrap.class);
    static final int MIN_LENGTH_PROD = 12;
    private static final Pattern USERNAME = Pattern.compile("[A-Za-z0-9._-]{3,50}");

    private final UserRepository users;
    private final PasswordEncoder encoder;
    private final boolean production;
    private final String username;
    private final String email;
    private final String password;
    private final boolean mustChange;

    public AdminBootstrap(UserRepository users, PasswordEncoder encoder, Environment env,
                          @Value("${app.bootstrap.admin.username:admin}") String username,
                          @Value("${app.bootstrap.admin.email:admin@jobfinder.local}") String email,
                          @Value("${app.bootstrap.admin.password:}") String password,
                          @Value("${app.bootstrap.admin.must-change-password:true}") boolean mustChange) {
        this.users = users;
        this.encoder = encoder;
        this.production = env.acceptsProfiles(Profiles.of("prod"));
        this.username = username == null ? "" : username.trim();
        this.email = email == null ? "" : email.trim();
        this.password = password == null ? "" : password;
        this.mustChange = mustChange;
    }

    @Override
    public void run(ApplicationArguments args) {
        if (users.existsByRole(Role.ADMIN)) return;

        if (!USERNAME.matcher(username).matches()) {
            throw new IllegalStateException("ADMIN_USERNAME non valido: 3-50 caratteri tra lettere, cifre, . _ -");
        }
        if (!email.contains("@") || email.length() > 255) {
            throw new IllegalStateException("ADMIN_EMAIL non valida");
        }
        users.findByUsernameIgnoreCaseOrEmailIgnoreCase(username, email).ifPresent(u -> {
            throw new IllegalStateException("Esiste già un utente \"" + u.getUsername()
                    + "\" con quello username o email ma non è amministratore: scegli altri valori in "
                    + "ADMIN_USERNAME / ADMIN_EMAIL");
        });

        String pwd = password;
        boolean generated = false;
        if (pwd.isEmpty()) {
            if (production) {
                throw new IllegalStateException("Produzione: non esiste nessun amministratore. Imposta ADMIN_PASSWORD "
                        + "(almeno " + MIN_LENGTH_PROD + " caratteri) per crearlo al primo avvio, poi toglila dal file .env.prod");
            }
            pwd = PasswordPolicy.temporary();
            generated = true;
        } else {
            try {
                PasswordPolicy.check(pwd, username);
            } catch (ApiException e) {
                throw new IllegalStateException("ADMIN_PASSWORD non valida: " + e.getMessage());
            }
            if (production && pwd.length() < MIN_LENGTH_PROD) {
                throw new IllegalStateException("Produzione: ADMIN_PASSWORD deve avere almeno " + MIN_LENGTH_PROD + " caratteri");
            }
        }

        User admin = new User();
        admin.setUsername(username);
        admin.setEmail(email);
        admin.setPassword(encoder.encode(pwd));
        admin.setFirstName("Admin");
        admin.setLastName("JobFinder");
        admin.setRole(Role.ADMIN);
        admin.setMustChangePassword(generated || mustChange);
        users.save(admin);

        if (generated) {
            log.warn("""

                    ================ PRIMO AVVIO ================
                    Creato l'amministratore "{}" con una password casuale (mostrata una sola volta):
                        {}
                    Al primo accesso il portale chiede di sceglierne una nuova.
                    =============================================""", username, pwd);
        } else {
            log.info("Creato l'amministratore \"{}\" con la password di ADMIN_PASSWORD{}", username,
                    admin.isMustChangePassword() ? " (da cambiare al primo accesso)" : "");
        }
    }
}
