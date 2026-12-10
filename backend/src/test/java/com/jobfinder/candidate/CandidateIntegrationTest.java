package com.jobfinder.candidate;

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
import org.springframework.mock.web.MockMultipartFile;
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
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** Profilo e CV del candidato su un PostgreSQL vero: caricamento, duplicati, storico, cifratura, isolamento tra utenti, cancellazione. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class CandidateIntegrationTest {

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

    private record Login(String username, String bearer, long id) {}

    private Login newUser() throws Exception {
        String name = "cand" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        users.save(u);
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("username", name, "password", PASSWORD))))
                .andExpect(status().isOk()).andReturn();
        return new Login(name, json.readTree(r.getResponse().getContentAsString()).get("token").asText(), users.findByUsername(name).orElseThrow().getId());
    }

    private static String auth(Login l) {
        return "Bearer " + l.bearer();
    }

    private MvcResult upload(Login l, String filename, byte[] bytes, int expected) throws Exception {
        return mvc.perform(multipart("/api/candidate/cv")
                        .file(new MockMultipartFile("file", filename, "application/octet-stream", bytes))
                        .header("Authorization", auth(l)))
                .andExpect(status().is(expected)).andReturn();
    }

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private JsonNode list(Login l) throws Exception {
        return body(mvc.perform(get("/api/candidate/cv").header("Authorization", auth(l))).andExpect(status().isOk()).andReturn());
    }

    // ---------- CV ----------

    @Test
    void siCaricaUnPdfEIlTestoEIlFileSiRecuperano() throws Exception {
        Login u = newUser();
        byte[] pdf = CvFixtures.cvPdf("Mario Rossi");
        JsonNode res = body(upload(u, "CV Mario.pdf", pdf, 201));
        assertThat(res.get("duplicate").asBoolean()).isFalse();
        assertThat(res.get("cv").get("type").asText()).isEqualTo("PDF");
        assertThat(res.get("cv").get("current").asBoolean()).isTrue();
        assertThat(res.get("cv").get("filename").asText()).isEqualTo("CV Mario.pdf");
        long id = res.get("cv").get("id").asLong();

        mvc.perform(get("/api/candidate/cv/" + id + "/text").header("Authorization", auth(u)))
                .andExpect(status().isOk());
        String text = body(mvc.perform(get("/api/candidate/cv/" + id + "/text").header("Authorization", auth(u))).andReturn()).get("text").asText();
        assertThat(text).contains("Mario Rossi").contains("Spring Boot");

        MvcResult file = mvc.perform(get("/api/candidate/cv/" + id + "/file").header("Authorization", auth(u)))
                .andExpect(status().isOk()).andReturn();
        assertThat(file.getResponse().getContentAsByteArray()).isEqualTo(pdf);
        assertThat(file.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(file.getResponse().getHeader("Content-Disposition")).startsWith("attachment");
        assertThat(file.getResponse().getHeader("X-Content-Type-Options")).isEqualTo("nosniff");
        assertThat(file.getResponse().getHeader("Cache-Control")).contains("no-store");
    }

    @Test
    void siCaricaUnDocx() throws Exception {
        Login u = newUser();
        JsonNode res = body(upload(u, "cv.docx", CvFixtures.cvDocx("Anna Verdi"), 201));
        assertThat(res.get("cv").get("type").asText()).isEqualTo("DOCX");
    }

    @Test
    void ilTipoSiRiconoscePerIlContenutoENonPerLEstensione() throws Exception {
        Login u = newUser();
        // un PDF vero con estensione sbagliata viene accettato e rinominato
        JsonNode ok = body(upload(u, "curriculum.txt", CvFixtures.cvPdf("Mario Rossi"), 201));
        assertThat(ok.get("cv").get("filename").asText()).isEqualTo("curriculum.pdf");
        // un file di testo con estensione .pdf no
        upload(u, "finto.pdf", "solo testo, non un documento vero e proprio, anche se lungo abbastanza".getBytes(StandardCharsets.UTF_8), 422);
    }

    @Test
    void ilContenutoNelDatabaseECifrato() throws Exception {
        Login u = newUser();
        byte[] pdf = CvFixtures.cvPdf("Nome Segretissimo Da Cifrare");
        long id = body(upload(u, "cv.pdf", pdf, 201)).get("cv").get("id").asLong();
        byte[] stored = jdbc.queryForObject("SELECT content_encrypted FROM cv_documents WHERE id = ?", byte[].class, id);
        String storedText = jdbc.queryForObject("SELECT text_encrypted FROM cv_documents WHERE id = ?", String.class, id);
        assertThat(new String(stored, StandardCharsets.ISO_8859_1)).doesNotContain("%PDF").doesNotContain("Segretissimo");
        assertThat(storedText).startsWith("v2:").doesNotContain("Segretissimo");
        assertThat(stored.length).isGreaterThan(pdf.length);   // iv + tag
    }

    @Test
    void ilCvCopiatoSuUnAltroUtenteNonSiDecifra() throws Exception {
        Login a = newUser();
        Login b = newUser();
        long idA = body(upload(a, "a.pdf", CvFixtures.cvPdf("Persona A"), 201)).get("cv").get("id").asLong();
        long idB = body(upload(b, "b.pdf", CvFixtures.cvPdf("Persona B"), 201)).get("cv").get("id").asLong();
        // chi avesse accesso al database copia il contenuto cifrato di A nella riga di B: non deve leggersi
        jdbc.update("UPDATE cv_documents SET content_encrypted = (SELECT content_encrypted FROM cv_documents WHERE id = ?) WHERE id = ?", idA, idB);
        mvc.perform(get("/api/candidate/cv/" + idB + "/file").header("Authorization", auth(b))).andExpect(status().is5xxServerError());
    }

    @Test
    void ilStessoFileNonSiDuplicaMaTornaCorrente() throws Exception {
        Login u = newUser();
        byte[] first = CvFixtures.cvPdf("Mario Rossi");
        long id1 = body(upload(u, "uno.pdf", first, 201)).get("cv").get("id").asLong();
        long id2 = body(upload(u, "due.pdf", CvFixtures.cvDocx("Mario Rossi"), 201)).get("cv").get("id").asLong();
        assertThat(id2).isNotEqualTo(id1);

        JsonNode again = body(upload(u, "uno-copia.pdf", first, 201));
        assertThat(again.get("duplicate").asBoolean()).isTrue();
        assertThat(again.get("cv").get("id").asLong()).isEqualTo(id1);
        JsonNode l = list(u);
        assertThat(l).hasSize(2);
        assertThat(currentId(l)).isEqualTo(id1);
    }

    private long currentId(JsonNode list) {
        long found = -1;
        int n = 0;
        for (JsonNode c : list) if (c.get("current").asBoolean()) { found = c.get("id").asLong(); n++; }
        assertThat(n).as("un solo CV corrente").isEqualTo(1);
        return found;
    }

    @Test
    void iCvPrecedentiRestanoNelloStoricoESiPuoCambiareQuelloCorrente() throws Exception {
        Login u = newUser();
        long id1 = body(upload(u, "uno.pdf", CvFixtures.cvPdf("Uno"), 201)).get("cv").get("id").asLong();
        long id2 = body(upload(u, "due.pdf", CvFixtures.cvPdf("Due"), 201)).get("cv").get("id").asLong();
        assertThat(currentId(list(u))).isEqualTo(id2);
        mvc.perform(put("/api/candidate/cv/" + id1 + "/current").header("Authorization", auth(u))).andExpect(status().isOk());
        assertThat(currentId(list(u))).isEqualTo(id1);
    }

    @Test
    void eliminandoIlCvCorrenteIlPiuRecenteRimastoDiventaCorrente() throws Exception {
        Login u = newUser();
        long id1 = body(upload(u, "uno.pdf", CvFixtures.cvPdf("Uno"), 201)).get("cv").get("id").asLong();
        long id2 = body(upload(u, "due.pdf", CvFixtures.cvPdf("Due"), 201)).get("cv").get("id").asLong();
        mvc.perform(delete("/api/candidate/cv/" + id2).header("Authorization", auth(u))).andExpect(status().isNoContent());
        JsonNode l = list(u);
        assertThat(l).hasSize(1);
        assertThat(currentId(l)).isEqualTo(id1);
        mvc.perform(delete("/api/candidate/cv/" + id1).header("Authorization", auth(u))).andExpect(status().isNoContent());
        assertThat(list(u)).isEmpty();
    }

    @Test
    void unUtenteNonVedeNeToccaIcvDiUnAltro() throws Exception {
        Login a = newUser();
        Login b = newUser();
        long id = body(upload(a, "a.pdf", CvFixtures.cvPdf("Persona A"), 201)).get("cv").get("id").asLong();
        assertThat(list(b)).isEmpty();
        for (String path : List.of("/text", "/file")) {
            mvc.perform(get("/api/candidate/cv/" + id + path).header("Authorization", auth(b))).andExpect(status().isNotFound());
        }
        mvc.perform(put("/api/candidate/cv/" + id + "/current").header("Authorization", auth(b))).andExpect(status().isNotFound());
        mvc.perform(delete("/api/candidate/cv/" + id).header("Authorization", auth(b))).andExpect(status().isNotFound());
        assertThat(list(a)).hasSize(1);
    }

    @Test
    void senzaAccessoSiRispondeNonAutorizzato() throws Exception {
        mvc.perform(get("/api/candidate/cv")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/candidate/profile")).andExpect(status().isUnauthorized());
        mvc.perform(delete("/api/candidate")).andExpect(status().isUnauthorized());
    }

    @Test
    void controlliSuiFileCaricati() throws Exception {
        Login u = newUser();
        upload(u, "vuoto.pdf", new byte[0], 400);
        upload(u, "grande.pdf", new byte[CvService.MAX_BYTES + 1], 413);
        upload(u, "scansione.pdf", CvFixtures.pdf(1), 422);
        mvc.perform(multipart("/api/candidate/cv").header("Authorization", auth(u))).andExpect(status().isBadRequest());
        assertThat(list(u)).isEmpty();
    }

    @Test
    void conIlCookieIlCaricamentoRichiedeIlValoreCsrf() throws Exception {
        Login u = newUser();
        MvcResult r = mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username", u.username(), "password", PASSWORD)))).andReturn();
        Cookie session = r.getResponse().getCookie("jf_session");
        String csrf = r.getResponse().getCookie("XSRF-TOKEN").getValue();
        MockMultipartFile f = new MockMultipartFile("file", "cv.pdf", "application/pdf", CvFixtures.cvPdf("Mario Rossi"));
        mvc.perform(multipart("/api/candidate/cv").file(f).cookie(session)).andExpect(status().isForbidden());
        mvc.perform(multipart("/api/candidate/cv").file(f).cookie(session, new Cookie("XSRF-TOKEN", csrf)).header("X-XSRF-TOKEN", csrf))
                .andExpect(status().isCreated());
    }

    @Test
    void troppiCaricamentiRavvicinatiVengonoLimitati() throws Exception {
        Login u = newUser();
        for (int i = 0; i < CvService.UPLOADS_PER_WINDOW; i++) {
            upload(u, "x" + i + ".pdf", ("non un documento valido numero " + i).getBytes(StandardCharsets.UTF_8), 422);
        }
        upload(u, "x.pdf", "ancora un file non valido, di nuovo".getBytes(StandardCharsets.UTF_8), 429);
    }

    @Test
    void nonSiSuperaIlNumeroMassimoDiCv() throws Exception {
        Login u = newUser();
        for (int i = 0; i < CvService.MAX_CVS_PER_USER; i++) {
            jdbc.update("INSERT INTO cv_documents (user_id, filename, content_type, size_bytes, sha256, content_encrypted, is_current) VALUES (?, ?, 'application/pdf', 1, ?, ?, FALSE)",
                    u.id(), "f" + i + ".pdf", "h" + i + "-" + UUID.randomUUID(), new byte[]{1});
        }
        upload(u, "nuovo.pdf", CvFixtures.cvPdf("Mario Rossi"), 409);
    }

    // ---------- cache dell'IA ----------

    @Test
    void caricareOEliminareUnCvSvuotaLaCacheDellIaDellUtente() throws Exception {
        Login u = newUser();
        Login other = newUser();
        putCache(u, "k1");
        putCache(other, "k2");
        long id = body(upload(u, "uno.pdf", CvFixtures.cvPdf("Uno"), 201)).get("cv").get("id").asLong();
        assertThat(cacheRows(u)).isZero();
        assertThat(cacheRows(other)).isEqualTo(1);
        putCache(u, "k3");
        mvc.perform(delete("/api/candidate/cv/" + id).header("Authorization", auth(u))).andExpect(status().isNoContent());
        assertThat(cacheRows(u)).isZero();
        assertThat(cacheRows(other)).isEqualTo(1);
    }

    private void putCache(Login l, String key) {
        jdbc.update("INSERT INTO ai_cache (cache_key, user_id, provider, model, prompt_version, response_encrypted, expires_at) VALUES (?, ?, 'fake', 'm', 'v1', 'x', NOW() + INTERVAL '1 day')",
                key + "-" + l.id() + "-" + UUID.randomUUID(), l.id());
    }

    private int cacheRows(Login l) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM ai_cache WHERE user_id = ?", Integer.class, l.id());
    }

    // ---------- profilo ----------

    private MvcResult putProfile(Login l, Map<String, Object> body, int expected) throws Exception {
        return mvc.perform(put("/api/candidate/profile").header("Authorization", auth(l)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(body))).andExpect(status().is(expected)).andReturn();
    }

    @Test
    void ilProfiloVuotoHaValoriDiDefault() throws Exception {
        Login u = newUser();
        JsonNode p = body(mvc.perform(get("/api/candidate/profile").header("Authorization", auth(u))).andExpect(status().isOk()).andReturn());
        assertThat(p.get("skills")).isEmpty();
        assertThat(p.get("remotePreference").asText()).isEqualTo("ANY");
        assertThat(p.get("updatedAt").isNull()).isTrue();
    }

    @Test
    void ilProfiloSiSalvaEPulisce() throws Exception {
        Login u = newUser();
        Map<String, Object> req = new java.util.HashMap<>();
        req.put("headline", "  Sviluppatore​ Java \u0007 ");
        req.put("summary", "Riga uno\r\n\r\n\r\n\r\nRiga due");
        req.put("experience", "2019-2024 Azienda X: backend");
        req.put("skills", List.of("Java", " java ", "Spring Boot", "C++, C#", "", "SQL"));
        req.put("languages", List.of("Italiano", "Inglese B2"));
        req.put("yearsExperience", 6);
        req.put("desiredRoles", List.of("Backend developer"));
        req.put("desiredLocations", List.of("Milano", "Monza"));
        req.put("remotePreference", "HYBRID");
        JsonNode p = body(putProfile(u, req, 200));
        assertThat(p.get("headline").asText()).isEqualTo("Sviluppatore Java");
        assertThat(p.get("summary").asText()).isEqualTo("Riga uno\n\nRiga due");
        List<String> skills = new java.util.ArrayList<>();
        p.get("skills").forEach(n -> skills.add(n.asText()));
        assertThat(skills).containsExactly("Java", "Spring Boot", "C++ C#", "SQL");   // doppioni e vuoti tolti, virgole tolte
        assertThat(p.get("yearsExperience").asInt()).isEqualTo(6);
        assertThat(p.get("remotePreference").asText()).isEqualTo("HYBRID");
        assertThat(p.get("updatedAt").isNull()).isFalse();

        // un secondo salvataggio aggiorna la stessa riga
        req.put("headline", "Nuovo titolo");
        putProfile(u, req, 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM candidate_profiles WHERE user_id = ?", Integer.class, u.id())).isEqualTo(1);
    }

    @Test
    void ilProfiloRifiutaValoriNonValidi() throws Exception {
        Login u = newUser();
        putProfile(u, Map.of("yearsExperience", 99), 400);
        putProfile(u, Map.of("yearsExperience", -1), 400);
        putProfile(u, Map.of("remotePreference", "SEMPRE"), 400);
        putProfile(u, Map.of("headline", "x".repeat(201)), 400);
        putProfile(u, Map.of("summary", "x".repeat(3001)), 400);
        putProfile(u, Map.of("experience", "x".repeat(8001)), 400);
        putProfile(u, Map.of("skills", List.of("x".repeat(61))), 400);
        putProfile(u, Map.of("skills", java.util.stream.IntStream.range(0, 41).mapToObj(i -> "voce" + i).toList()), 400);
    }

    @Test
    void ilProfiloDiUnUtenteNonSiMescolaConQuelloDiUnAltro() throws Exception {
        Login a = newUser();
        Login b = newUser();
        putProfile(a, Map.of("headline", "Profilo di A"), 200);
        JsonNode pb = body(mvc.perform(get("/api/candidate/profile").header("Authorization", auth(b))).andReturn());
        assertThat(pb.get("headline").asText()).isEmpty();
    }

    // ---------- cancellazione completa ----------

    @Test
    void eliminareIDatiDelCandidatoCancellaTuttoMaNonAccount() throws Exception {
        Login u = newUser();
        Login other = newUser();
        upload(u, "uno.pdf", CvFixtures.cvPdf("Uno"), 201);
        upload(other, "altro.pdf", CvFixtures.cvPdf("Altro"), 201);
        putProfile(u, Map.of("headline", "Da cancellare"), 200);
        putCache(u, "k");
        long adId = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), 'Titolo') RETURNING id
                """, Long.class);
        jdbc.update("INSERT INTO generated_letters (user_id, job_ad_id, content_encrypted, provider, prompt_version) VALUES (?, ?, 'x', 'fake', 'v1')", u.id(), adId);
        jdbc.update("INSERT INTO job_ad_scores (user_id, job_ad_id, kind, details_json, method_version) VALUES (?, ?, 'ATS', '{}', 'v1')", u.id(), adId);

        mvc.perform(delete("/api/candidate").header("Authorization", auth(u))).andExpect(status().isNoContent());

        for (String t : List.of("cv_documents", "candidate_profiles", "generated_letters", "job_ad_scores", "ai_cache")) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM " + t + " WHERE user_id = ?", Integer.class, u.id())).as(t).isZero();
        }
        assertThat(users.findByUsername(u.username())).isPresent();
        assertThat(list(other)).hasSize(1);   // i dati degli altri restano
    }
}
