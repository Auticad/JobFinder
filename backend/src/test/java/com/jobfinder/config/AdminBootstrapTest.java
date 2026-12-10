package com.jobfinder.config;

import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Creazione del primo amministratore all'avvio (senza database: il repository è simulato). */
class AdminBootstrapTest {

    private final UserRepository users = mock(UserRepository.class);
    private final PasswordEncoder encoder = new BCryptPasswordEncoder(4);

    private AdminBootstrap bootstrap(boolean prod, String username, String email, String password, boolean mustChange) {
        MockEnvironment env = new MockEnvironment();
        if (prod) env.setActiveProfiles("prod");
        return new AdminBootstrap(users, encoder, env, username, email, password, mustChange);
    }

    private User saved() {
        ArgumentCaptor<User> c = ArgumentCaptor.forClass(User.class);
        verify(users).save(c.capture());
        return c.getValue();
    }

    @Test
    void creaLAdminDaVariabiliDAmbiente() {
        bootstrap(true, "capo", "capo@example.it", "UnaPasswordLunga2030", true).run(null);
        User u = saved();
        assertThat(u.getUsername()).isEqualTo("capo");
        assertThat(u.getRole()).isEqualTo(Role.ADMIN);
        assertThat(u.isMustChangePassword()).isTrue();
        assertThat(u.getPassword()).isNotEqualTo("UnaPasswordLunga2030");
        assertThat(encoder.matches("UnaPasswordLunga2030", u.getPassword())).isTrue();
    }

    @Test
    void conMustChangeFalsoLaPasswordResta() {
        bootstrap(false, "admin", "admin@example.it", "Prova2030xx", false).run(null);
        assertThat(saved().isMustChangePassword()).isFalse();
    }

    @Test
    void nonFaNienteSeEsisteGiaUnAdmin() {
        when(users.existsByRole(Role.ADMIN)).thenReturn(true);
        bootstrap(true, "admin", "admin@example.it", "", true).run(null);
        verify(users, never()).save(any());
    }

    @Test
    void inProduzioneSenzaPasswordNonParte() {
        assertThatThrownBy(() -> bootstrap(true, "admin", "admin@example.it", "", true).run(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD");
        verify(users, never()).save(any());
    }

    @Test
    void inProduzioneRifiutaPasswordCorte() {
        assertThatThrownBy(() -> bootstrap(true, "admin", "admin@example.it", "Corta2030", true).run(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("12");
    }

    @Test
    void rifiutaPasswordCheNonRispettanoLeRegole() {
        assertThatThrownBy(() -> bootstrap(false, "admin", "admin@example.it", "soloLettereQui", true).run(null))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("ADMIN_PASSWORD");
    }

    @Test
    void inSviluppoSenzaPasswordNeGeneraUnaCasualeDaCambiare() {
        bootstrap(false, "admin", "admin@example.it", "", false).run(null);
        User u = saved();
        assertThat(u.isMustChangePassword()).isTrue();          // anche con must-change=false: password generata
        assertThat(u.getPassword()).startsWith("$2");
    }

    @Test
    void rifiutaUsernameEdEmailNonValidi() {
        assertThatThrownBy(() -> bootstrap(false, "a b", "admin@example.it", "Prova2030xx", true).run(null))
                .hasMessageContaining("ADMIN_USERNAME");
        assertThatThrownBy(() -> bootstrap(false, "admin", "senza-chiocciola", "Prova2030xx", true).run(null))
                .hasMessageContaining("ADMIN_EMAIL");
    }

    @Test
    void segnalaUnConflittoConUnUtenteNormale() {
        User other = new User();
        other.setUsername("admin");
        when(users.findByUsernameIgnoreCaseOrEmailIgnoreCase("admin", "admin@example.it")).thenReturn(Optional.of(other));
        assertThatThrownBy(() -> bootstrap(false, "admin", "admin@example.it", "Prova2030xx", true).run(null))
                .hasMessageContaining("non è amministratore");
    }
}
