package com.jobfinder.auth;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sessione su cookie HttpOnly: attributi dei cookie, protezione CSRF, rinnovo a rotazione con rilevamento del
 * riuso, logout, cambio password e account disattivato. Usa un PostgreSQL vero (Testcontainers).
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class SessionIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    // ---------- utilità ----------

    private String newUser() {
        String name = "sess" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.test");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        users.save(u);
        return name;
    }

    private MvcResult login(String username) throws Exception {
        return mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", username, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
    }

    private static String cookie(MvcResult r, String name) {
        Cookie c = r.getResponse().getCookie(name);
        return c == null ? null : c.getValue();
    }

    private static String setCookieHeader(MvcResult r, String name) {
        return r.getResponse().getHeaders("Set-Cookie").stream().filter(h -> h.startsWith(name + "=")).findFirst().orElse("");
    }

    private MvcResult refresh(String refreshToken, String csrfCookie, String csrfHeader) throws Exception {
        var req = post("/api/auth/refresh").cookie(new Cookie("jf_refresh", refreshToken), new Cookie("XSRF-TOKEN", csrfCookie));
        if (csrfHeader != null) req.header("X-XSRF-TOKEN", csrfHeader);
        return mvc.perform(req).andReturn();
    }

    // ---------- cookie ----------

    @Test
    void ilLoginImpostaICookieConGliAttributiDiSicurezza() throws Exception {
        MvcResult r = login(newUser());
        String session = setCookieHeader(r, "jf_session");
        String refresh = setCookieHeader(r, "jf_refresh");
        String csrf = setCookieHeader(r, "XSRF-TOKEN");
        assertThat(session).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/");
        assertThat(refresh).contains("HttpOnly").contains("SameSite=Lax").contains("Path=/api/auth");
        assertThat(csrf).doesNotContain("HttpOnly").contains("SameSite=Lax");
        // di test il cookie non è Secure (in produzione lo è di default)
        assertThat(session).doesNotContain("Secure");
    }

    @Test
    void ilCookieDiSessioneAutenticaLeLetture() throws Exception {
        String user = newUser();
        MvcResult r = login(user);
        mvc.perform(get("/api/auth/me").cookie(new Cookie("jf_session", cookie(r, "jf_session"))))
                .andExpect(status().isOk());
        mvc.perform(get("/api/auth/me")).andExpect(status().isUnauthorized());
    }

    // ---------- CSRF ----------

    @Test
    void conIlCookieUnaRichiestaCheModificaDatiSenzaCsrfEdRifiutata() throws Exception {
        MvcResult r = login(newUser());
        String csrf = cookie(r, "XSRF-TOKEN");
        Cookie session = new Cookie("jf_session", cookie(r, "jf_session"));
        String body = json.writeValueAsString(Map.of("granted", false));

        mvc.perform(put("/api/ai/consent").cookie(session).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/ai/consent").cookie(session, new Cookie("XSRF-TOKEN", csrf)).header("X-XSRF-TOKEN", "altro")
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/ai/consent").cookie(session, new Cookie("XSRF-TOKEN", csrf)).header("X-XSRF-TOKEN", csrf)
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk());
    }

    @Test
    void conBearerNonServeIlValoreCsrf() throws Exception {
        MvcResult r = login(newUser());
        String token = json.readTree(r.getResponse().getContentAsString()).get("token").asText();
        mvc.perform(put("/api/ai/consent").header("Authorization", "Bearer " + token)
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of("granted", false))))
                .andExpect(status().isOk());
    }

    @Test
    void ilValoreCsrfDiUnAltroUtenteNonVale() throws Exception {
        MvcResult vittima = login(newUser());
        MvcResult attaccante = login(newUser());
        String csrfAttaccante = cookie(attaccante, "XSRF-TOKEN");
        Cookie session = new Cookie("jf_session", cookie(vittima, "jf_session"));
        mvc.perform(put("/api/ai/consent").cookie(session, new Cookie("XSRF-TOKEN", csrfAttaccante))
                        .header("X-XSRF-TOKEN", csrfAttaccante).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("granted", false))))
                .andExpect(status().isForbidden());
        // anche il rinnovo controlla che il valore sia dell'utente del token
        assertThat(refresh(cookie(vittima, "jf_refresh"), csrfAttaccante, csrfAttaccante).getResponse().getStatus())
                .isEqualTo(403);
    }

    @Test
    void ilLoginFunzionaAnchePartendoDaCookieVecchiSenzaCsrf() throws Exception {
        String user = newUser();
        MvcResult first = login(user);
        mvc.perform(post("/api/auth/login").cookie(new Cookie("jf_session", cookie(first, "jf_session")))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", user, "password", PASSWORD))))
                .andExpect(status().isOk());
    }

    // ---------- rinnovo ----------

    @Test
    void ilRinnovoRichiedeCsrfEDaUnNuovoTokenDiRinnovo() throws Exception {
        MvcResult r = login(newUser());
        String oldRefresh = cookie(r, "jf_refresh");
        String csrf = cookie(r, "XSRF-TOKEN");

        assertThat(refresh(oldRefresh, csrf, null).getResponse().getStatus()).isEqualTo(403);

        MvcResult ok = refresh(oldRefresh, csrf, csrf);
        assertThat(ok.getResponse().getStatus()).isEqualTo(200);
        assertThat(cookie(ok, "jf_refresh")).isNotBlank().isNotEqualTo(oldRefresh);
        assertThat(cookie(ok, "jf_session")).isNotBlank();
    }

    @Test
    void untokenGiaUsatoDopoLaToleranzaRevocaTutteLaSessione() throws Exception {
        MvcResult r = login(newUser());
        String first = cookie(r, "jf_refresh");
        String csrf = cookie(r, "XSRF-TOKEN");
        MvcResult second = refresh(first, csrf, csrf);
        String newest = cookie(second, "jf_refresh");

        // entro la tolleranza (due schede che rinnovano insieme) il vecchio token vale ancora
        assertThat(refresh(first, csrf, csrf).getResponse().getStatus()).isEqualTo(200);

        // oltre la tolleranza il riuso è sospetto: 401 e la famiglia viene revocata
        jdbc.update("UPDATE refresh_tokens SET used_at = used_at - INTERVAL '1 minute' WHERE token_hash = ?",
                SessionService.hash(first));
        assertThat(refresh(first, csrf, csrf).getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh(newest, csrf, csrf).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void ilLogoutRevocaIlRinnovoECancellaICookie() throws Exception {
        MvcResult r = login(newUser());
        String refreshToken = cookie(r, "jf_refresh");
        String csrf = cookie(r, "XSRF-TOKEN");

        MvcResult out = mvc.perform(post("/api/auth/logout").cookie(new Cookie("jf_refresh", refreshToken)))
                .andExpect(status().isNoContent()).andReturn();
        assertThat(setCookieHeader(out, "jf_session")).contains("Max-Age=0");
        assertThat(setCookieHeader(out, "jf_refresh")).contains("Max-Age=0");
        assertThat(refresh(refreshToken, csrf, csrf).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void ilCambioPasswordChiudeLeSessioniPrecedenti() throws Exception {
        String user = newUser();
        MvcResult old = login(user);
        MvcResult current = login(user);
        String csrf = cookie(current, "XSRF-TOKEN");

        mvc.perform(post("/api/auth/change-password")
                        .cookie(new Cookie("jf_session", cookie(current, "jf_session")), new Cookie("XSRF-TOKEN", csrf))
                        .header("X-XSRF-TOKEN", csrf).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("currentPassword", PASSWORD, "newPassword", "Nuova2030xyzabc"))))
                .andExpect(status().isOk());

        assertThat(refresh(cookie(old, "jf_refresh"), csrf, csrf).getResponse().getStatus()).isEqualTo(401);
        assertThat(refresh(cookie(current, "jf_refresh"), csrf, csrf).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void unAccountDisattivatoNonPuoRinnovare() throws Exception {
        String user = newUser();
        MvcResult r = login(user);
        String csrf = cookie(r, "XSRF-TOKEN");
        jdbc.update("UPDATE users SET enabled = FALSE WHERE username = ?", user);
        assertThat(refresh(cookie(r, "jf_refresh"), csrf, csrf).getResponse().getStatus()).isEqualTo(401);
    }
}
