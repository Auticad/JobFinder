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
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Allenamento (Fase 12): progresso per utente, azzeramento e preparazione a partire da un annuncio. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class InterviewTrainingIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    private record Login(String bearer, long id) {}

    private Login newUser() throws Exception {
        String name = "trn" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        users.save(u);
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", name, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return new Login("Bearer " + json.readTree(r.getResponse().getContentAsString()).get("token").asText(),
                users.findByUsername(name).orElseThrow().getId());
    }

    private JsonNode call(Login l, MockHttpServletRequestBuilder req, int expected) throws Exception {
        MvcResult r = mvc.perform(req.header("Authorization", l.bearer()).contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().is(expected)).andReturn();
        String body = r.getResponse().getContentAsString();
        return body.isBlank() ? null : json.readTree(body);
    }

    private JsonNode mark(Login l, String questionId, String status, int expected) throws Exception {
        return call(l, put("/api/interview/progress/" + questionId).content(json.writeValueAsString(Map.of("status", status))), expected);
    }

    private JsonNode progress(Login l) throws Exception {
        return call(l, get("/api/interview/progress"), 200);
    }

    private long savedAd(Login owner, String title, String excerpt, String full) {
        long adId = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt, description_full)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, 'Acme', 'Milano', ?, ?) RETURNING id
                """, Long.class, title, excerpt, full);
        jdbc.update("INSERT INTO user_ad_states (user_id, job_ad_id, saved) VALUES (?, ?, TRUE)", owner.id(), adId);
        return adId;
    }

    @Test
    void senzaLoginNonSiVedeNulla() throws Exception {
        mvc.perform(get("/api/interview/progress")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/interview/prepare").param("adId", "1")).andExpect(status().isUnauthorized());
        mvc.perform(put("/api/interview/progress/java-01").contentType(MediaType.APPLICATION_JSON).content("{\"status\":\"KNOWN\"}"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void siSegnaUnaDomandaESiCambiaOSiTogliIlSegno() throws Exception {
        Login u = newUser();
        assertThat(progress(u).size()).isZero();

        assertThat(mark(u, "java-01", "KNOWN", 200).get("status").asText()).isEqualTo("KNOWN");
        mark(u, "java-02", "review", 200);   // maiuscole indifferenti
        JsonNode list = progress(u);
        assertThat(list.size()).isEqualTo(2);

        mark(u, "java-01", "REVIEW", 200);   // cambia lo stato, non duplica la riga
        assertThat(progress(u).size()).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT status FROM interview_progress WHERE user_id = ? AND question_id = 'java-01'",
                String.class, u.id())).isEqualTo("REVIEW");

        JsonNode removed = mark(u, "java-01", "NONE", 200);
        assertThat(removed.get("status").isNull()).isTrue();
        assertThat(progress(u).size()).isEqualTo(1);
    }

    @Test
    void domandaInesistenteEStatoNonValidoDannoErrore() throws Exception {
        Login u = newUser();
        mark(u, "non-esiste-99", "KNOWN", 404);
        mark(u, "java-01", "FORSE", 400);
        mark(u, "java-01", "", 400);
        assertThat(progress(u).size()).isZero();
    }

    @Test
    void ognUtenteVedeSoloIlProprioProgresso() throws Exception {
        Login a = newUser();
        Login b = newUser();
        mark(a, "react-01", "KNOWN", 200);
        assertThat(progress(a).size()).isEqualTo(1);
        assertThat(progress(b).size()).isZero();
        call(b, delete("/api/interview/progress"), 200);
        assertThat(progress(a).size()).isEqualTo(1);   // l'azzeramento dell'altro non tocca i miei segni
    }

    @Test
    void siAzzeraUnArgomentoOTutto() throws Exception {
        Login u = newUser();
        mark(u, "java-01", "KNOWN", 200);
        mark(u, "java-02", "REVIEW", 200);
        mark(u, "react-01", "KNOWN", 200);

        JsonNode r1 = call(u, delete("/api/interview/progress").param("topic", "java"), 200);
        assertThat(r1.get("removed").asInt()).isEqualTo(2);
        assertThat(progress(u).size()).isEqualTo(1);

        call(u, delete("/api/interview/progress").param("topic", "inventato"), 400);

        JsonNode r2 = call(u, delete("/api/interview/progress"), 200);
        assertThat(r2.get("removed").asInt()).isEqualTo(1);
        assertThat(progress(u).size()).isZero();
    }

    @Test
    void leRigheDiDomandeTolteDalBancoNonSiVedono() throws Exception {
        Login u = newUser();
        jdbc.update("INSERT INTO interview_progress (user_id, question_id, status) VALUES (?, 'vecchia-77', 'KNOWN')", u.id());
        mark(u, "java-01", "KNOWN", 200);
        JsonNode list = progress(u);
        assertThat(list.size()).isEqualTo(1);
        assertThat(list.get(0).get("questionId").asText()).isEqualTo("java-01");
    }

    @Test
    void laPreparazioneSuggeriscegliArgomentiDelLannuncio() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Sviluppatore Java", "Cerchiamo un junior",
                "Richiesti: Spring Boot, API REST, PostgreSQL e Docker. Gradita conoscenza di React.");
        JsonNode prep = call(u, get("/api/interview/prepare").param("adId", String.valueOf(adId)), 200);
        assertThat(prep.get("adId").asLong()).isEqualTo(adId);
        assertThat(prep.get("title").asText()).isEqualTo("Sviluppatore Java");
        assertThat(prep.get("company").asText()).isEqualTo("Acme");
        java.util.List<String> topics = new java.util.ArrayList<>();
        prep.get("topics").forEach(t -> topics.add(t.get("topic").asText()));
        assertThat(topics).contains("java", "spring-boot", "rest", "db-app", "docker", "react");
        assertThat(topics).doesNotContain("javascript");
    }

    @Test
    void laPreparazioneValeSoloPerGliAnnunciDellUtente() throws Exception {
        Login owner = newUser();
        Login other = newUser();
        long adId = savedAd(owner, "Dev", "Java", null);
        call(other, get("/api/interview/prepare").param("adId", String.valueOf(adId)), 404);
        call(owner, get("/api/interview/prepare").param("adId", "99999999"), 404);
    }
}
