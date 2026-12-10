package com.jobfinder.ranking;

import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Alias suggeriti per le competenze del profilo: proposti solo se compaiono negli annunci dell'utente e fanno trovare la
 * competenza dove oggi non risulta; niente IA, niente modifiche al profilo, isolamento tra utenti.
 */
@SpringBootTest(properties = {"app.ai.provider=none", "app.ranking.max-ads=50"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class AliasSuggestionIntegrationTest {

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
        String name = "ali" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        u.setFirstName("Giuseppe");
        u.setLastName("Verdi");
        users.save(u);
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", name, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return new Login(name, json.readTree(r.getResponse().getContentAsString()).get("token").asText(),
                users.findByUsername(name).orElseThrow().getId());
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private MvcResult call(Login l, MockHttpServletRequestBuilder b, int expected) throws Exception {
        return mvc.perform(b.header("Authorization", "Bearer " + l.bearer())).andExpect(status().is(expected)).andReturn();
    }

    private void profile(Login l, List<String> skills) throws Exception {
        Map<String, Object> p = Map.of("headline", "Analista", "summary", "Dati e report", "experience", "Sei anni",
                "skills", skills, "languages", List.of(), "desiredRoles", List.of("Data Analyst"),
                "desiredLocations", List.of("Milano"), "remotePreference", "ANY");
        call(l, put("/api/candidate/profile").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(p)), 200);
    }

    private long ad(Login owner, String title, String fullText, String excerpt) {
        long id = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt,
                                     description_full, remote, published_at)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, 'Acme', 'Milano', ?, ?, FALSE, NOW())
                RETURNING id
                """, Long.class, title, excerpt, fullText);
        Long robot = jdbc.query("SELECT id FROM search_robots WHERE user_id = ? LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null, owner.id());
        if (robot == null) {
            robot = jdbc.queryForObject("INSERT INTO search_robots (user_id, name, keywords) VALUES (?, 'Robot di prova', 'x') RETURNING id",
                    Long.class, owner.id());
        }
        jdbc.update("INSERT INTO robot_job_ads (robot_id, job_ad_id) VALUES (?, ?)", robot, id);
        return id;
    }

    private JsonNode suggestions(Login l) throws Exception {
        return body(call(l, get("/api/candidate/skills/alias-suggestions"), 200));
    }

    @Test
    void senzaCompetenzeOSenzaAnnunciNonSuggeriNulla() throws Exception {
        Login u = newUser();
        JsonNode none = suggestions(u);
        assertThat(none.get("suggestions")).isEmpty();
        assertThat(none.get("notes").get(0).asText()).contains("competenze");
        profile(u, List.of("Power BI"));
        JsonNode noAds = suggestions(u);
        assertThat(noAds.get("adsAnalyzed").asInt()).isZero();
        assertThat(noAds.get("suggestions")).isEmpty();
    }

    @Test
    void proponeSoloLeVariantiCheCompaionoEFannoTrovareLaCompetenza() throws Exception {
        Login u = newUser();
        profile(u, List.of("Power BI", "PostgreSQL", "Kubernetes"));
        ad(u, "Analista", "Cerchiamo esperienza con PowerBI e reportistica", "x");
        ad(u, "BI developer", "Dashboard in PowerBI, database Postgres", "x");
        ad(u, "Data engineer", "Esperienza con Power BI e PostgreSQL", "x");   // già trovate: nessun guadagno
        ad(u, "Cuoco", "Cucina e ristorante", "x");

        JsonNode r = suggestions(u);
        assertThat(r.get("adsAnalyzed").asInt()).isEqualTo(4);
        Map<String, JsonNode> by = new java.util.LinkedHashMap<>();
        for (JsonNode s : r.get("suggestions")) by.put(s.get("skill").asText() + "/" + s.get("alias").asText(), s);

        assertThat(by).containsKeys("Power BI/PowerBI", "PostgreSQL/Postgres");
        assertThat(by.get("Power BI/PowerBI").get("newAds").asInt()).isEqualTo(2);
        assertThat(by.get("Power BI/PowerBI").get("example").asText()).containsIgnoringCase("powerbi");
        assertThat(by.get("PostgreSQL/Postgres").get("newAds").asInt()).isEqualTo(1);
        // «K8s» non compare in nessun annuncio: nessun suggerimento per Kubernetes
        assertThat(by.keySet()).noneMatch(k -> k.startsWith("Kubernetes/"));
    }

    @Test
    void unAliasGiaPresenteNonVieneRipropostoEIlProfiloNonCambia() throws Exception {
        Login u = newUser();
        profile(u, List.of("Power BI | PowerBI"));
        ad(u, "Analista", "Esperienza con PowerBI", "x");
        assertThat(suggestions(u).get("suggestions")).isEmpty();

        profile(u, List.of("Power BI"));
        assertThat(suggestions(u).get("suggestions")).hasSize(1);
        JsonNode p = body(call(u, get("/api/candidate/profile"), 200));
        assertThat(p.get("skills").get(0).asText()).isEqualTo("Power BI");
    }

    @Test
    void sonoTenutiInContoLaDescrizioneCompletaELEstrattoESoloGliAnnunciDellUtente() throws Exception {
        Login u = newUser();
        Login other = newUser();
        profile(u, List.of("Power BI"));
        ad(other, "Altrui", "PowerBI PowerBI PowerBI", "x");
        assertThat(suggestions(u).get("suggestions")).isEmpty();

        // descrizione completa assente: si legge l'estratto
        long id = ad(u, "Analista", "ignorata", "Dashboard in PowerBI");
        jdbc.update("UPDATE job_ads SET description_full = NULL WHERE id = ?", id);
        JsonNode r = suggestions(u);
        assertThat(r.get("suggestions")).hasSize(1);
        assertThat(r.get("suggestions").get(0).get("alias").asText()).isEqualTo("PowerBI");
    }

    @Test
    void serveLAutenticazione() throws Exception {
        mvc.perform(get("/api/candidate/skills/alias-suggestions")).andExpect(status().is4xxClientError());
    }
}
