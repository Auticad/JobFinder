package com.jobfinder.interview;

import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Lettura del banco di domande tramite l'API: solo per utenti loggati, filtri, lingua e parametri non validi. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class QuestionBankIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    private String login() throws Exception {
        String name = "qbk" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        users.save(u);
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", name, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return "Bearer " + json.readTree(r.getResponse().getContentAsString()).get("token").asText();
    }

    private JsonNode call(String bearer, String url, int expected, String... params) throws Exception {
        var req = get(url).header("Authorization", bearer);
        for (int i = 0; i < params.length; i += 2) req = req.param(params[i], params[i + 1]);
        MvcResult r = mvc.perform(req).andExpect(status().is(expected)).andReturn();
        return json.readTree(r.getResponse().getContentAsString());
    }

    @Test
    void senzaLoginNonSiLeggeNulla() throws Exception {
        mvc.perform(get("/api/interview/questions")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/interview/topics")).andExpect(status().isUnauthorized());
    }

    @Test
    void glIArgomentiHannoIlTitoloNellaLinguaRichiesta() throws Exception {
        String b = login();
        JsonNode it = call(b, "/api/interview/topics", 200);
        JsonNode en = call(b, "/api/interview/topics", 200, "lang", "en");
        assertThat(it.size()).isGreaterThanOrEqualTo(11).isEqualTo(en.size());
        String itTitle = null, enTitle = null;
        for (JsonNode t : it) if (t.get("topic").asText().equals("hr")) itTitle = t.get("title").asText();
        for (JsonNode t : en) if (t.get("topic").asText().equals("hr")) enTitle = t.get("title").asText();
        assertThat(itTitle).isEqualTo("Colloquio HR");
        assertThat(enTitle).isEqualTo("HR interview");
    }

    @Test
    void leDomandeSiFiltranoPerTipoArgomentoLivelloELingua() throws Exception {
        String b = login();
        JsonNode all = call(b, "/api/interview/questions", 200);
        assertThat(all.size()).isGreaterThanOrEqualTo(150);

        JsonNode java = call(b, "/api/interview/questions", 200, "topic", "java", "level", "1");
        assertThat(java.size()).isGreaterThan(0);
        for (JsonNode q : java) {
            assertThat(q.get("topic").asText()).isEqualTo("java");
            assertThat(q.get("level").asInt()).isEqualTo(1);
            assertThat(q.get("answer").asText()).isNotBlank();
        }
        JsonNode itFirst = call(b, "/api/interview/questions", 200, "topic", "java", "level", "1").get(0);
        JsonNode enFirst = call(b, "/api/interview/questions", 200, "topic", "java", "level", "1", "lang", "en").get(0);
        assertThat(itFirst.get("id").asText()).isEqualTo(enFirst.get("id").asText());
        assertThat(itFirst.get("question").asText()).isNotEqualTo(enFirst.get("question").asText());
        assertThat(call(b, "/api/interview/questions", 200, "kind", "hr").size()).isGreaterThanOrEqualTo(25);
        assertThat(call(b, "/api/interview/questions", 200, "kind", "tech").size()).isGreaterThanOrEqualTo(100);
    }

    @Test
    void iParametriNonValidiDannoErrore400() throws Exception {
        String b = login();
        call(b, "/api/interview/questions", 400, "lang", "fr");
        call(b, "/api/interview/questions", 400, "level", "4");
        call(b, "/api/interview/questions", 400, "level", "0");
        call(b, "/api/interview/questions", 400, "kind", "altro");
        call(b, "/api/interview/topics", 400, "lang", "xx");
    }
}
