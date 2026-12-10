package com.jobfinder.security;

import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import static org.assertj.core.api.Assertions.assertThat;

class CsrfGuardTest {

    private final CsrfGuard guard = new CsrfGuard(new JwtProperties("un-segreto-di-prova-lungo-almeno-32-caratteri", 30));

    private static MockHttpServletRequest request(String method, String cookie, String header) {
        MockHttpServletRequest r = new MockHttpServletRequest(method, "/api/x");
        if (cookie != null) r.setCookies(new Cookie(CsrfGuard.COOKIE, cookie));
        if (header != null) r.addHeader(CsrfGuard.HEADER, header);
        return r;
    }

    @Test
    void ilValoreFirmatoPerLUtenteEUgualeNelCookieENellIntestazioneEVale() {
        String t = guard.newToken("mario");
        assertThat(guard.valid(request("POST", t, t), "mario")).isTrue();
    }

    @Test
    void cookieEIntestazioneDevonoCoincidere() {
        String t = guard.newToken("mario");
        assertThat(guard.valid(request("POST", t, t + "x"), "mario")).isFalse();
        assertThat(guard.valid(request("POST", t, null), "mario")).isFalse();
        assertThat(guard.valid(request("POST", null, t), "mario")).isFalse();
        assertThat(guard.valid(request("POST", "", ""), "mario")).isFalse();
    }

    @Test
    void unValoreNonFirmatoONonDiQuestUtenteNonVale() {
        // doppio invio "semplice": cookie e intestazione uguali ma inventati da chi attacca
        assertThat(guard.valid(request("POST", "abc", "abc"), "mario")).isFalse();
        assertThat(guard.valid(request("POST", "abc.def", "abc.def"), "mario")).isFalse();
        // valore valido ma di un altro utente (es. preso dal proprio account)
        String altrui = guard.newToken("luigi");
        assertThat(guard.valid(request("POST", altrui, altrui), "mario")).isFalse();
        // firma alterata
        String t = guard.newToken("mario");
        String alterato = t.substring(0, t.length() - 2) + (t.endsWith("AA") ? "BB" : "AA");
        assertThat(guard.valid(request("POST", alterato, alterato), "mario")).isFalse();
    }

    @Test
    void unaChiaveDiversaNonAccettaIValoriAltrui() {
        CsrfGuard altro = new CsrfGuard(new JwtProperties("un-altro-segreto-diverso-e-lungo-abbastanza", 30));
        String t = altro.newToken("mario");
        assertThat(guard.valid(request("POST", t, t), "mario")).isFalse();
    }

    @Test
    void soloLeLettureSonoSicure() {
        assertThat(guard.isUnsafe(request("GET", null, null))).isFalse();
        assertThat(guard.isUnsafe(request("OPTIONS", null, null))).isFalse();
        for (String m : new String[]{"POST", "PUT", "PATCH", "DELETE"}) {
            assertThat(guard.isUnsafe(request(m, null, null))).as(m).isTrue();
        }
    }

    @Test
    void iValoriGeneratiSonoDiversi() {
        assertThat(guard.newToken("mario")).isNotEqualTo(guard.newToken("mario")).hasSizeGreaterThan(60);
    }
}
