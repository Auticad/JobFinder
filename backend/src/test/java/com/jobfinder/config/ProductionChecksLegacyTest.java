package com.jobfinder.config;

import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Database creati da versioni vecchie, che avevano utenti iniziali con password note (ora pubbliche nel codice
 * storico): in produzione l'admin deve cambiarla e "mario" viene disattivato. Il repository è simulato.
 */
class ProductionChecksLegacyTest {

    private static final String JWT = "Zq8v3Lx1Rt6Yp0Kd4Hs7Wm2Nc9Bf5Gj8Ue3Ia6Ol1Pr4Ty7Xe0Vb2Qn5Mk9Jh3Ds";
    private final UserRepository users = mock(UserRepository.class);
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private User user(String name, String password) {
        User u = new User();
        u.setUsername(name);
        u.setPassword(encoder.encode(password));
        return u;
    }

    @Test
    void neutralizzaGliAccountDellaVecchiaInstallazione() {
        User admin = user("admin", "Admin123!");
        User mario = user("mario", "Utente123!");
        when(users.findByUsername("admin")).thenReturn(Optional.of(admin));
        when(users.findByUsername("mario")).thenReturn(Optional.of(mario));

        new ProductionChecks(JWT, "k", users, encoder).secureSeedAccounts();

        assertThat(admin.isMustChangePassword()).isTrue();
        assertThat(mario.isEnabled()).isFalse();
    }

    @Test
    void nonToccaAccountConPasswordDiversa() {
        User admin = user("admin", "UnaAltraPassword2030");
        when(users.findByUsername("admin")).thenReturn(Optional.of(admin));

        new ProductionChecks(JWT, "k", users, encoder).secureSeedAccounts();

        assertThat(admin.isMustChangePassword()).isFalse();
        verify(users, never()).save(any());
    }
}
