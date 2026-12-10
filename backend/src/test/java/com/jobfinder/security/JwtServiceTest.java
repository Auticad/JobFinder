package com.jobfinder.security;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.*;

class JwtServiceTest {

    private static final String SECRET = "test-secret-test-secret-test-secret-test-secret-1234";

    @Test
    void generaEValidaIlToken() {
        JwtService jwt = new JwtService(new JwtProperties(SECRET, 60));
        String token = jwt.generateToken("mario", "USER");
        assertThat(jwt.validateAndGetUsername(token)).isEqualTo("mario");
        assertThat(jwt.getExpirationSeconds()).isEqualTo(3600);
    }

    @Test
    void rifiutaUnTokenFirmatoConUnAltroSegreto() {
        String token = new JwtService(new JwtProperties(SECRET, 60)).generateToken("mario", "USER");
        JwtService other = new JwtService(new JwtProperties(SECRET.replace('1', '9'), 60));
        assertThat(other.validateAndGetUsername(token)).isNull();
        assertThat(other.validate("non-un-token")).isNull();
    }

    @Test
    void rifiutaUnSegretoCorto() {
        assertThatThrownBy(() -> new JwtService(new JwtProperties("corto", 60)))
                .isInstanceOf(IllegalStateException.class);
    }
}
