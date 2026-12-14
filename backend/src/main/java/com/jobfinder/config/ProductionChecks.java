package com.jobfinder.config;

import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.annotation.Profile;
import org.springframework.context.event.EventListener;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Controlli all'avvio con il profilo "prod":
 * <ul>
 *   <li>il backend non parte con il segreto JWT di sviluppo o senza la chiave di cifratura delle impostazioni;</li>
 *   <li>difesa per database creati da versioni precedenti, che avevano utenti iniziali con password note:
 *       l'admin con quella password deve cambiarla al primo accesso, l'utente di prova "mario" viene disattivato
 *       (le installazioni nuove non hanno più questi utenti: vedi {@link AdminBootstrap}).</li>
 * </ul>
 */
@Component
@Profile("prod")
public class ProductionChecks {

    private static final Logger log = LoggerFactory.getLogger(ProductionChecks.class);
    static final List<String> WEAK_SECRETS = List.of("dev-only-secret", "cambiami");

    private final UserRepository users;
    private final PasswordEncoder encoder;

    public ProductionChecks(@Value("${app.jwt.secret}") String jwtSecret,
                            @Value("${app.settings.encryption-key:}") String encryptionKey,
                            UserRepository users, PasswordEncoder encoder) {
        this.users = users;
        this.encoder = encoder;
        String s = jwtSecret == null ? "" : jwtSecret;
        if (s.length() < 48 || WEAK_SECRETS.stream().anyMatch(s::contains)) {
            throw new IllegalStateException("Produzione: JWT_SECRET deve essere una stringa casuale di almeno 48 "
                    + "caratteri (es. openssl rand -base64 48)");
        }
        if (encryptionKey == null || encryptionKey.isBlank()) {
            throw new IllegalStateException("Produzione: imposta SETTINGS_ENCRYPTION_KEY (openssl rand -base64 32)");
        }
    }

    @EventListener(ApplicationReadyEvent.class)
    @Transactional
    public void secureSeedAccounts() {
        users.findByUsername("admin").filter(u -> encoder.matches("Admin123!", u.getPassword()))
                .filter(u -> !u.isMustChangePassword())
                .ifPresent(u -> {
                    u.setMustChangePassword(true);
                    users.save(u);
                    log.warn("Produzione: l'admin usa ancora la password iniziale, dovrà cambiarla al primo accesso");
                });
        users.findByUsername("mario").filter(User::isEnabled)
                .filter(u -> encoder.matches("Utente123!", u.getPassword()))
                .ifPresent(u -> {
                    u.setEnabled(false);
                    users.save(u);
                    log.warn("Produzione: disattivato l'utente di prova \"mario\" con la password iniziale");
                });
    }
}
