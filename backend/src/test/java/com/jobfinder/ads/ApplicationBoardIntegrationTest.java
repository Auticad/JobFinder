package com.jobfinder.ads;

import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.core.io.ClassPathResource;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Stati della candidatura (Fase 9): i sei stati, il vecchio nome INTERVIEW, la migrazione dei dati esistenti,
 * i dati con cui la pagina Candidature compone la bacheca («Da candidare» = salvati senza candidatura) e l'isolamento tra utenti.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class ApplicationBoardIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;

    private record Login(String username, String bearer, long id) {}

    private Login newUser() throws Exception {
        String name = "brd" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        u.setFirstName("Anna");
        u.setLastName("Prova");
        users.save(u);
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", name, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return new Login(name, json.readTree(r.getResponse().getContentAsString()).get("token").asText(),
                users.findByUsername(name).orElseThrow().getId());
    }

    private static String auth(Login l) {
        return "Bearer " + l.bearer();
    }

    /** Annuncio salvato dall'utente (quindi visibile a lui e a nessun altro), senza candidatura. */
    private long savedAd(Login owner, String title) {
        long adId = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, 'Acme', 'Milano', 'Sviluppatore Java') RETURNING id
                """, Long.class, title);
        jdbc.update("INSERT INTO user_ad_states (user_id, job_ad_id, saved) VALUES (?, ?, TRUE)", owner.id(), adId);
        return adId;
    }

    private MvcResult setState(Login l, long adId, Object body, int expected) throws Exception {
        return mvc.perform(patch("/api/ads/" + adId + "/state").header("Authorization", auth(l))
                        .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(body)))
                .andExpect(status().is(expected)).andReturn();
    }

    private JsonNode search(Login l, String state) throws Exception {
        MvcResult r = mvc.perform(get("/api/ads").param("state", state).param("size", "100").header("Authorization", auth(l)))
                .andExpect(status().isOk()).andReturn();
        return json.readTree(r.getResponse().getContentAsString()).get("items");
    }

    private List<Long> ids(JsonNode items) {
        List<Long> out = new ArrayList<>();
        items.forEach(n -> out.add(n.get("id").asLong()));
        return out;
    }

    @Test
    void tuttiGliStatiSonoAccettatiEQuelloNonValidoNo() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev Java");
        for (String s : List.of("APPLIED", "INTERVIEW_HR", "INTERVIEW_TECH", "OFFER", "REJECTED", "NO_REPLY")) {
            JsonNode item = json.readTree(setState(u, adId, Map.of("applicationStatus", s), 200).getResponse().getContentAsString());
            assertThat(item.get("applicationStatus").asText()).isEqualTo(s);
        }
        setState(u, adId, Map.of("applicationStatus", "ASSUNTO"), 400);
        assertThat(jdbc.queryForObject("SELECT application_status FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                String.class, u.id(), adId)).isEqualTo("NO_REPLY");
    }

    @Test
    void ilVecchioNomeColloquioVieneLettoComeColloquioHr() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev Java");
        JsonNode item = json.readTree(setState(u, adId, Map.of("applicationStatus", "interview"), 200).getResponse().getContentAsString());
        assertThat(item.get("applicationStatus").asText()).isEqualTo("INTERVIEW_HR");
    }

    @Test
    void laMigrazioneSpostaIColloquiEsistentiInHrSenzaToccareLeDate() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev Java");
        Timestamp changed = Timestamp.valueOf("2026-11-01 10:00:00");
        jdbc.update("""
                UPDATE user_ad_states SET application_status = 'INTERVIEW', applied_at = ?, status_changed_at = ?
                WHERE user_id = ? AND job_ad_id = ?
                """, changed, changed, u.id(), adId);

        String sql = new ClassPathResource("db/migration/V22__application_statuses.sql").getContentAsString(StandardCharsets.UTF_8);
        jdbc.execute(sql);

        Map<String, Object> row = jdbc.queryForMap(
                "SELECT application_status, status_changed_at FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?", u.id(), adId);
        assertThat(row.get("application_status")).isEqualTo("INTERVIEW_HR");
        assertThat((Timestamp) row.get("status_changed_at")).isEqualTo(changed);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM user_ad_states WHERE application_status = 'INTERVIEW'", Long.class)).isZero();
    }

    @Test
    void laBachecaSiComponeDaSalvatiSenzaCandidaturaEDaCandidature() throws Exception {
        Login u = newUser();
        long daCandidare = savedAd(u, "Da candidare");
        long inColloquio = savedAd(u, "In colloquio");

        // «Da candidare»: salvato e senza stato
        assertThat(ids(search(u, "saved"))).contains(daCandidare, inColloquio);
        assertThat(ids(search(u, "applied"))).doesNotContain(daCandidare, inColloquio);

        setState(u, inColloquio, Map.of("applicationStatus", "INTERVIEW_TECH"), 200);
        JsonNode applied = search(u, "applied");
        assertThat(ids(applied)).containsExactly(inColloquio);
        assertThat(applied.get(0).get("applicationStatus").asText()).isEqualTo("INTERVIEW_TECH");
        assertThat(applied.get(0).get("saved").asBoolean()).isTrue();

        // rimessa «Da candidare»: stato tolto, resta salvato
        JsonNode back = json.readTree(setState(u, inColloquio, Map.of("applicationStatus", "", "saved", true), 200).getResponse().getContentAsString());
        assertThat(back.get("applicationStatus").isNull()).isTrue();
        assertThat(back.get("saved").asBoolean()).isTrue();
        assertThat(ids(search(u, "applied"))).isEmpty();

        // tolta dalla bacheca: non è più né salvata né candidata
        setState(u, daCandidare, Map.of("saved", false), 200);
        assertThat(ids(search(u, "saved"))).doesNotContain(daCandidare);
    }

    @Test
    void laDataDelCambioSiAggiornaSoloQuandoLoStatoCambia() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev Java");
        setState(u, adId, Map.of("applicationStatus", "APPLIED"), 200);
        Timestamp first = jdbc.queryForObject("SELECT status_changed_at FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Timestamp.class, u.id(), adId);
        assertThat(first).isNotNull();

        jdbc.update("UPDATE user_ad_states SET status_changed_at = ? WHERE user_id = ? AND job_ad_id = ?",
                Timestamp.valueOf("2026-10-01 09:00:00"), u.id(), adId);
        setState(u, adId, Map.of("applicationStatus", "APPLIED"), 200);   // stesso stato: nessun cambio
        assertThat(jdbc.queryForObject("SELECT status_changed_at FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Timestamp.class, u.id(), adId)).isEqualTo(Timestamp.valueOf("2026-10-01 09:00:00"));

        setState(u, adId, Map.of("applicationStatus", "INTERVIEW_HR"), 200);  // stato nuovo: la data si aggiorna
        assertThat(jdbc.queryForObject("SELECT status_changed_at FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Timestamp.class, u.id(), adId)).isAfter(Timestamp.valueOf("2026-10-02 00:00:00"));
    }

    @Test
    void laPanoramicaContaTuttiISeiStati() throws Exception {
        Login u = newUser();
        long a = savedAd(u, "A");
        long b = savedAd(u, "B");
        setState(u, a, Map.of("applicationStatus", "NO_REPLY"), 200);
        setState(u, b, Map.of("applicationStatus", "INTERVIEW_TECH"), 200);

        MvcResult r = mvc.perform(get("/api/dashboard").header("Authorization", auth(u))).andExpect(status().isOk()).andReturn();
        JsonNode apps = json.readTree(r.getResponse().getContentAsString()).get("applications");
        List<String> keys = new ArrayList<>();
        apps.propertyNames().forEach(keys::add);
        assertThat(keys).containsExactly("APPLIED", "INTERVIEW_HR", "INTERVIEW_TECH", "OFFER", "REJECTED", "NO_REPLY");
        assertThat(apps.get("NO_REPLY").asLong()).isEqualTo(1);
        assertThat(apps.get("INTERVIEW_TECH").asLong()).isEqualTo(1);
        assertThat(apps.get("APPLIED").asLong()).isZero();
    }

    @Test
    void unAltroUtenteNonPuoCambiareLoStatoDiUnAnnuncioNonSuo() throws Exception {
        Login owner = newUser();
        Login other = newUser();
        long adId = savedAd(owner, "Riservato");
        setState(other, adId, Map.of("applicationStatus", "OFFER"), 404);
        assertThat(jdbc.queryForObject("SELECT application_status FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                String.class, owner.id(), adId)).isNull();
    }
}
