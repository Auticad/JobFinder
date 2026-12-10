package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Regole di AiService su un PostgreSQL vero, con un provider finto "esterno": consenso, cache, quota giornaliera,
 * budget mensile, registro dei costi e cancellazione della cache alla revoca del consenso.
 */
@SpringBootTest(properties = {"app.ai.provider=fake", "app.ai.daily-limit-per-user=2", "app.ai.monthly-budget-usd=5"})
@ActiveProfiles("test")
@Testcontainers
@Import(AiServiceIntegrationTest.FakeConfig.class)
class AiServiceIntegrationTest {

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Provider finto: conta le chiamate e costa 3000 + 1000 milionesimi di dollaro per risposta. */
    static class FakeProvider implements AiProvider {
        final AtomicInteger calls = new AtomicInteger();
        @Override public String id() { return "fake"; }
        @Override public boolean available() { return true; }
        @Override public boolean external() { return true; }
        @Override public String model() { return "fake-model"; }
        @Override public AiCompletion complete(AiPrompt prompt, int max) {
            calls.incrementAndGet();
            return new AiCompletion("Risposta " + calls.get(), "fake-model", 1500, 100);
        }
        @Override public long costMicroUsd(AiCompletion c) { return 4000; }
    }

    @TestConfiguration
    static class FakeConfig {
        @Bean FakeProvider fakeProvider() { return new FakeProvider(); }
    }

    @Autowired AiService ai;
    @Autowired FakeProvider fake;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;

    private long userId;

    @BeforeEach
    void nuovoUtente() {
        String name = "ai" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.test");
        u.setPassword("non-usata");
        u.setRole(Role.USER);
        userId = users.save(u).getId();
        jdbc.update("DELETE FROM ai_usage WHERE cost_micro_usd > 1000000000");   // pulizia del test sul budget
    }

    private static AiRequest request(String annuncio) {
        return new AiRequest("LETTER", "v1", "Scrivi una lettera.", List.of(new AiDocument("annuncio", annuncio)),
                "Scrivi.", 300);
    }

    @Test
    void senzaConsensoIlTestoNonEsceDalPortale() {
        int before = fake.calls.get();
        assertThatThrownBy(() -> ai.run(userId, request("Annuncio A")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
        assertThat(fake.calls.get()).isEqualTo(before);
        assertThat(ai.status(userId).consentGranted()).isFalse();
    }

    @Test
    void conIlConsensoRispondeEUnaSecondaRichiestaUgualeVieneDallaCache() {
        ai.grantConsent(userId);
        int before = fake.calls.get();

        AiResult first = ai.run(userId, request("Annuncio B"));
        AiResult second = ai.run(userId, request("Annuncio B"));

        assertThat(first.cached()).isFalse();
        assertThat(second.cached()).isTrue();
        assertThat(second.text()).isEqualTo(first.text());
        assertThat(fake.calls.get()).isEqualTo(before + 1);

        // la cache salva il testo cifrato, mai in chiaro
        String stored = jdbc.queryForObject("SELECT response_encrypted FROM ai_cache WHERE user_id = ?", String.class, userId);
        assertThat(stored).startsWith("v1:").doesNotContain("Risposta");

        // registro: una chiamata reale con costo e una da cache a costo zero
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id = ? AND cache_hit = FALSE AND cost_micro_usd = 4000",
                Integer.class, userId)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id = ? AND cache_hit = TRUE AND cost_micro_usd = 0",
                Integer.class, userId)).isEqualTo(1);
    }

    @Test
    void unTestoDiversoOUnaVersioneDelPromptDiversaNonUsanoLaCache() {
        ai.grantConsent(userId);
        AiResult a = ai.run(userId, request("Annuncio C1"));
        AiResult b = ai.run(userId, new AiRequest("LETTER", "v2", "Scrivi una lettera.",
                List.of(new AiDocument("annuncio", "Annuncio C1")), "Scrivi.", 300));
        assertThat(a.cached()).isFalse();
        assertThat(b.cached()).isFalse();
    }

    @Test
    void laQuotaGiornalieraContaSoloLeChiamateRealiENonLeRisposteInCache() {
        ai.grantConsent(userId);
        ai.run(userId, request("D1"));
        ai.run(userId, request("D1"));       // da cache: non conta
        ai.run(userId, request("D2"));       // seconda chiamata reale
        assertThatThrownBy(() -> ai.run(userId, request("D3")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS));
        // una risposta già in cache resta disponibile anche a quota esaurita
        assertThat(ai.run(userId, request("D2")).cached()).isTrue();
        assertThat(ai.status(userId).dailyUsed()).isEqualTo(2);
    }

    @Test
    void ilBudgetMensileEsauritoBloccaLeNuoveChiamate() {
        ai.grantConsent(userId);
        jdbc.update("INSERT INTO ai_usage (user_id, provider, purpose, cost_micro_usd) VALUES (?, 'fake', 'TEST', 6000000000)", userId);
        int before = fake.calls.get();
        assertThatThrownBy(() -> ai.run(userId, request("Annuncio E")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE));
        assertThat(fake.calls.get()).isEqualTo(before);
        assertThat(ai.status(userId).budgetExhausted()).isTrue();
    }

    @Test
    void revocareIlConsensoCancellaLaCacheERichiedeUnNuovoConsenso() {
        ai.grantConsent(userId);
        ai.run(userId, request("Annuncio F"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_cache WHERE user_id = ?", Integer.class, userId)).isEqualTo(1);

        ai.revokeConsent(userId);

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_cache WHERE user_id = ?", Integer.class, userId)).isZero();
        assertThatThrownBy(() -> ai.run(userId, request("Annuncio F")))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    void unTestoTroppoLungoVieneRifiutatoPrimaDiInviarlo() {
        ai.grantConsent(userId);
        String enorme = "x".repeat(70_000);
        assertThatThrownBy(() -> ai.run(userId, request(enorme)))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.BAD_REQUEST));
    }
}
