package com.jobfinder.api;

import com.jobfinder.config.ProductionChecks;
import com.jobfinder.user.Role;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import static org.assertj.core.api.Assertions.*;

/** Avvio con il profilo "prod" su un database nuovo (Testcontainers), con segreti robusti. */
@SpringBootTest(properties = {
        "app.jwt.secret=Zq8v3Lx1Rt6Yp0Kd4Hs7Wm2Nc9Bf5Gj8Ue3Ia6Ol1Pr4Ty7Xe0Vb2Qn5Mk9Jh3Ds",
        "app.settings.encryption-key=MDEyMzQ1Njc4OWFiY2RlZjAxMjM0NTY3ODlhYmNkZWY=",
        "app.bootstrap.admin.password=ProduzioneAdmin2030",
        "app.bootstrap.admin.must-change-password=true"})
@ActiveProfiles({"test", "prod"})
@Testcontainers
class ProductionChecksTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired UserRepository users;

    @Test
    void ilPrimoAmministratoreNascePerAvvioEDevePassareDalCambioPassword() {
        var admin = users.findByUsername("admin").orElseThrow();
        assertThat(admin.getRole()).isEqualTo(Role.ADMIN);
        assertThat(admin.isMustChangePassword()).isTrue();
        assertThat(admin.getPassword()).startsWith("$2");   // hash BCrypt, mai in chiaro
        assertThat(users.findByUsername("mario")).isEmpty(); // nessun utente di prova nelle migrazioni
        assertThat(users.count()).isEqualTo(1);
    }

    @Test
    void rifiutaISegretiDiSviluppo() {
        var enc = new BCryptPasswordEncoder();
        assertThatThrownBy(() -> new ProductionChecks("dev-only-secret-change-me-dev-only-secret-change-me", "k", users, enc))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("JWT_SECRET");
        assertThatThrownBy(() -> new ProductionChecks("x".repeat(64), "", users, enc))
                .isInstanceOf(IllegalStateException.class).hasMessageContaining("SETTINGS_ENCRYPTION_KEY");
    }
}
