package com.jobfinder.security;

import com.jobfinder.common.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;

import static org.assertj.core.api.Assertions.*;

class LoginAttemptServiceTest {

    /** Orologio spostabile a mano. */
    static class MutableClock extends Clock {
        Instant now = Instant.parse("2026-12-03T10:00:00Z");
        @Override public ZoneOffset getZone() { return ZoneOffset.UTC; }
        @Override public Clock withZone(java.time.ZoneId zone) { return this; }
        @Override public Instant instant() { return now; }
    }

    @Test
    void bloccaDopoICinqueErroriESbloccaDopoLaFinestra() {
        MutableClock clock = new MutableClock();
        LoginAttemptService s = new LoginAttemptService(5, 20, Duration.ofMinutes(15), clock);
        for (int i = 0; i < 4; i++) s.failed("Mario", "1.2.3.4");
        assertThatCode(() -> s.checkAllowed("mario", "1.2.3.4")).doesNotThrowAnyException();
        s.failed("mario", "1.2.3.4");
        assertThatThrownBy(() -> s.checkAllowed("MARIO ", "5.6.7.8"))
                .isInstanceOf(ApiException.class)
                .satisfies(e -> assertThat(((ApiException) e).getStatus()).isEqualTo(HttpStatus.TOO_MANY_REQUESTS))
                .hasMessageContaining("15 minuti");
        assertThatCode(() -> s.checkAllowed("altro", "5.6.7.8")).doesNotThrowAnyException();
        clock.now = clock.now.plus(Duration.ofMinutes(16));
        assertThatCode(() -> s.checkAllowed("mario", "1.2.3.4")).doesNotThrowAnyException();
    }

    @Test
    void unAccessoRiuscitoAzzeraIlConteggio() {
        LoginAttemptService s = new LoginAttemptService(3, 20, Duration.ofMinutes(15), new MutableClock());
        s.failed("anna", "1.1.1.1");
        s.failed("anna", "1.1.1.1");
        s.succeeded("anna");
        s.failed("anna", "1.1.1.1");
        assertThatCode(() -> s.checkAllowed("anna", "1.1.1.1")).doesNotThrowAnyException();
    }

    @Test
    void bloccaAncheLoStessoIndirizzoSuUtentiDiversi() {
        LoginAttemptService s = new LoginAttemptService(5, 3, Duration.ofMinutes(15), new MutableClock());
        s.failed("a", "9.9.9.9");
        s.failed("b", "9.9.9.9");
        s.failed("c", "9.9.9.9");
        assertThatThrownBy(() -> s.checkAllowed("d", "9.9.9.9")).isInstanceOf(ApiException.class);
    }
}
