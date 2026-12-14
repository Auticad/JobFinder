package com.jobfinder.api;

import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import com.jobfinder.mail.MailService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;

import java.util.Map;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Test end-to-end delle API su un PostgreSQL vero (Testcontainers): migrazioni Flyway, login, permessi,
 * gestione utenti, primo accesso, recupero password, protezione dai tentativi ripetuti, Swagger.
 * Le email non partono: MailService è sostituito da un mock.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class ApiIntegrationTest {

    /** Stessa password di app.bootstrap.admin.password in application-test.yml. */
    private static final String ADMIN_PASSWORD = "ProvaAdmin2030";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @MockitoBean MailService mail;

    @BeforeEach
    void mailSimulata() {
        when(mail.send(anyString(), anyString(), anyString(), anyString()))
                .thenReturn(new MailService.SendResult(true, "mock"));
        when(mail.isSimulated()).thenReturn(true);
    }

    // ---------- utilità ----------

    private ResultActions post(String url, String token, Object body) throws Exception {
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post(url)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body));
        if (token != null) req.header("Authorization", "Bearer " + token);
        return mvc.perform(req);
    }

    private ResultActions get(String url, String token) throws Exception {
        var req = org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get(url);
        if (token != null) req.header("Authorization", "Bearer " + token);
        return mvc.perform(req);
    }

    private JsonNode body(ResultActions r) throws Exception {
        return json.readTree(r.andReturn().getResponse().getContentAsString());
    }

    private String login(String username, String password) throws Exception {
        return body(post("/api/auth/login", null, Map.of("username", username, "password", password))
                .andExpect(status().isOk())).path("token").asText();
    }

    private static String unique(String prefix) {
        return prefix + UUID.randomUUID().toString().substring(0, 8);
    }

    /** L'admin crea un utente e restituisce la password temporanea. */
    private String createUser(String adminToken, String username) throws Exception {
        JsonNode created = body(post("/api/admin/users", adminToken, Map.of(
                "username", username, "email", username + "@test.local",
                "firstName", "Prova", "lastName", "Test", "role", "USER", "sendEmail", false))
                .andExpect(status().isCreated()));
        assertThat(created.path("user").path("mustChangePassword").asBoolean()).isTrue();
        return created.path("temporaryPassword").asText();
    }

    /** Utente pronto all'uso: creato dall'admin e con la password già cambiata. Restituisce il token. */
    private String readyUser(String username, String password) throws Exception {
        String temp = createUser(login("admin", ADMIN_PASSWORD), username);
        String t = login(username, temp);
        return body(post("/api/auth/change-password", t, Map.of("currentPassword", temp, "newPassword", password))
                .andExpect(status().isOk())).path("token").asText();
    }

    // ---------- test ----------

    @Test
    void loginERichiesteProtette() throws Exception {
        post("/api/auth/login", null, Map.of("username", "admin", "password", "sbagliata"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.message").value("Credenziali non valide"));
        get("/api/robots", null).andExpect(status().isUnauthorized());
        get("/api/robots", "token-falso").andExpect(status().isUnauthorized());

        String admin = login("admin", ADMIN_PASSWORD);
        get("/api/auth/me", admin).andExpect(status().isOk()).andExpect(jsonPath("$.role").value("ADMIN"));
        get("/api/robots", admin).andExpect(status().isOk());
        get("/actuator/health", null).andExpect(status().isOk()).andExpect(jsonPath("$.status").value("UP"));
    }

    @Test
    void unUtenteNormaleNonEntraNellAmministrazione() throws Exception {
        String user = readyUser(unique("norm"), "Normale2030");
        get("/api/admin/users", user).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.message").value("Non hai i permessi per questa operazione"));
        get("/api/admin/runs", user).andExpect(status().isForbidden());
        get("/api/robots", user).andExpect(status().isOk());
    }

    @Test
    void primoAccessoObbligaACambiareLaPassword() throws Exception {
        String admin = login("admin", ADMIN_PASSWORD);
        String username = unique("nuovo");
        String temp = createUser(admin, username);

        String t = login(username, temp);
        get("/api/robots", t).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value("PASSWORD_CHANGE_REQUIRED"));
        get("/api/auth/me", t).andExpect(status().isOk()).andExpect(jsonPath("$.mustChangePassword").value(true));

        post("/api/auth/change-password", t, Map.of("currentPassword", "sbagliata", "newPassword", "Nuova2030x"))
                .andExpect(status().isBadRequest());
        post("/api/auth/change-password", t, Map.of("currentPassword", temp, "newPassword", "corta"))
                .andExpect(status().isBadRequest());
        // i token hanno la precisione del secondo: si cambia la password nel secondo successivo al login
        Thread.sleep(1100);
        String nuovo = body(post("/api/auth/change-password", t, Map.of("currentPassword", temp, "newPassword", "Nuova2030x"))
                .andExpect(status().isOk())).path("token").asText();

        get("/api/robots", nuovo).andExpect(status().isOk());
        // il vecchio token non vale più dopo il cambio password
        get("/api/robots", t).andExpect(status().isUnauthorized());
        login(username, "Nuova2030x");
    }

    @Test
    void unUtenteDisattivatoNonEntra() throws Exception {
        String admin = login("admin", ADMIN_PASSWORD);
        String username = unique("off");
        readyUser(username, "Spento2030");
        long id = 0;
        for (JsonNode u : body(get("/api/admin/users", admin).andExpect(status().isOk()))) {
            if (u.path("username").asText().equals(username)) id = u.path("id").asLong();
        }
        assertThat(id).isPositive();
        mvc.perform(put("/api/admin/users/" + id).header("Authorization", "Bearer " + admin)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("email", username + "@test.local", "role", "USER", "enabled", false))))
                .andExpect(status().isOk()).andExpect(jsonPath("$.enabled").value(false));
        post("/api/auth/login", null, Map.of("username", username, "password", "Spento2030"))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.message").value("Account disabilitato"));
    }

    @Test
    void recuperoPasswordConLinkMonouso() throws Exception {
        String username = unique("rec");
        readyUser(username, "Vecchia2030");

        // risposta identica per utenti esistenti e inesistenti
        String inesistente = body(post("/api/auth/forgot-password", null, Map.of("login", "nessuno-" + username))
                .andExpect(status().isOk())).path("message").asText();
        String esistente = body(post("/api/auth/forgot-password", null, Map.of("login", username + "@test.local"))
                .andExpect(status().isOk())).path("message").asText();
        assertThat(esistente).isEqualTo(inesistente);

        ArgumentCaptor<String> text = ArgumentCaptor.forClass(String.class);
        verify(mail).send(eq(username + "@test.local"), eq("JobFinder: recupero password"), anyString(), text.capture());
        Matcher m = Pattern.compile("token=([A-Za-z0-9_\\-]+)").matcher(text.getValue());
        assertThat(m.find()).isTrue();
        String token = m.group(1);

        get("/api/auth/reset-password/check?token=" + token, null).andExpect(status().isOk())
                .andExpect(jsonPath("$.username").value(username));
        post("/api/auth/reset-password", null, Map.of("token", token, "newPassword", "Nuova2030y"))
                .andExpect(status().isOk());
        post("/api/auth/reset-password", null, Map.of("token", token, "newPassword", "Altra2030z"))
                .andExpect(status().isBadRequest());
        login(username, "Nuova2030y");
    }

    @Test
    void troppiTentativiFallitiBloccanoIlLogin() throws Exception {
        String username = unique("lock");
        readyUser(username, "Giusta2030");
        for (int i = 0; i < 5; i++) {
            post("/api/auth/login", null, Map.of("username", username, "password", "sbagliata" + i))
                    .andExpect(status().isUnauthorized());
        }
        // anche la password giusta viene rifiutata finché dura il blocco
        post("/api/auth/login", null, Map.of("username", username, "password", "Giusta2030"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Troppi tentativi")));
    }

    @Test
    void ilProfiloNonAccettaUnEmailGiaUsata() throws Exception {
        String user = readyUser(unique("prof"), "Profilo2030");
        mvc.perform(put("/api/profile").header("Authorization", "Bearer " + user)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("firstName", "A", "lastName", "B",
                                "email", "admin@jobfinder.local"))))
                .andExpect(status().isBadRequest());
    }

    @Test
    void laDocumentazioneDelleApiEDisponibile() throws Exception {
        JsonNode docs = body(get("/api/docs", null).andExpect(status().isOk()));
        assertThat(docs.path("info").path("title").asText()).isEqualTo("JobFinder API");
        assertThat(docs.path("paths").has("/api/auth/login")).isTrue();
        assertThat(docs.path("paths").has("/api/robots")).isTrue();
    }
}
