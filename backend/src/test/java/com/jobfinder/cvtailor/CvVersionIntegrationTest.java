package com.jobfinder.cvtailor;

import com.jobfinder.ai.AiCompletion;
import com.jobfinder.ai.AiPrompt;
import com.jobfinder.ai.AiProvider;
import com.jobfinder.candidate.CvFixtures;
import com.jobfinder.user.Role;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.text.PDFTextStripper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockMultipartFile;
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

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * CV adattati su un PostgreSQL vero, con un provider finto "esterno" che registra i prompt: consenso, contenuto inviato
 * (e non inviato), cifratura, segnalazione dei numeri nuovi, risposta inutilizzabile, versioni a mano, modifica, isolamento
 * tra utenti, limite, esportazione in DOCX e PDF.
 */
@SpringBootTest(properties = {"app.ai.provider=fake", "app.ai.daily-limit-per-user=100", "app.ai.monthly-budget-usd=0"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@Import(CvVersionIntegrationTest.FakeConfig.class)
class CvVersionIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";
    private static final String TAILORED = "# Candidato Prova\n\n## Profilo\nSviluppatore Java con Spring Boot e PostgreSQL, dal 2015.\n\n## Competenze\n- Java, SQL, Docker, React";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    static class FakeProvider implements AiProvider {
        final List<AiPrompt> prompts = new ArrayList<>();
        volatile Function<AiPrompt, String> reply = p -> answer(TAILORED);
        @Override public String id() { return "fake"; }
        @Override public boolean available() { return true; }
        @Override public boolean external() { return true; }
        @Override public String model() { return "fake-model"; }
        @Override public synchronized AiCompletion complete(AiPrompt prompt, int max) {
            prompts.add(prompt);
            return new AiCompletion(reply.apply(prompt), "fake-model", 1500, 700);
        }
    }

    static String answer(String cv) {
        return "{\"cv\":\"" + cv.replace("\n", "\\n").replace("\"", "\\\"") + "\",\"changes\":[\"Spostato SQL in alto\"],\"gaps\":[\"Kubernetes\"]}";
    }

    @TestConfiguration
    static class FakeConfig {
        @Bean FakeProvider fakeProvider() { return new FakeProvider(); }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired FakeProvider fake;

    @BeforeEach
    void reset() {
        fake.prompts.clear();
        fake.reply = p -> answer(TAILORED);
    }

    // ---------- utilità ----------

    private record Login(String username, String bearer, long id) {}

    private Login newUser(String first, String last) throws Exception {
        String name = "cvt" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        u.setFirstName(first);
        u.setLastName(last);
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

    private JsonNode body(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    private void consent(Login l) throws Exception {
        mvc.perform(put("/api/ai/consent").header("Authorization", auth(l)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"granted\":true}")).andExpect(status().isOk());
    }

    private void uploadCv(Login l, String name) throws Exception {
        mvc.perform(multipart("/api/candidate/cv")
                        .file(new MockMultipartFile("file", "cv.pdf", "application/pdf", CvFixtures.cvPdf(name)))
                        .header("Authorization", auth(l)))
                .andExpect(status().isCreated());
    }

    private long ad(Login owner, String title, String company) {
        long adId = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, ?, 'Milano', 'Cerchiamo uno sviluppatore Java con SQL e Kubernetes') RETURNING id
                """, Long.class, title, company);
        jdbc.update("INSERT INTO user_ad_states (user_id, job_ad_id, saved) VALUES (?, ?, TRUE)", owner.id(), adId);
        return adId;
    }

    private MvcResult call(Login l, MockHttpServletRequestBuilder b, int expected) throws Exception {
        return mvc.perform(b.header("Authorization", auth(l))).andExpect(status().is(expected)).andReturn();
    }

    private MvcResult generate(Login l, Map<String, Object> req, int expected) throws Exception {
        return call(l, post("/api/cv-versions/generate").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req)), expected);
    }

    private MvcResult putVersion(Login l, long id, Map<String, Object> req, int expected) throws Exception {
        return call(l, org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put("/api/cv-versions/" + id)
                .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req)), expected);
    }

    /** Utente pronto: consenso, CV caricato. */
    private Login ready() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Candidato Prova");
        return u;
    }

    // ---------- generazione ----------

    @Test
    void senzaConsensoNienteLasciaIlPortale() throws Exception {
        Login u = newUser("Mario", "Rossi");
        uploadCv(u, "Candidato Prova");
        MvcResult r = generate(u, Map.of("adId", ad(u, "Dev Java", "Acme")), 403);
        assertThat(body(r).get("message").asText()).contains("acconsentire");
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void senzaCvNeProfiloNonSiGenera() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        MvcResult r = generate(u, Map.of("adId", ad(u, "Dev", "Acme")), 400);
        assertThat(body(r).get("message").asText()).contains("CV").contains("profilo");
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void servonoUnAnnuncioOLeIndicazioni() throws Exception {
        Login u = ready();
        assertThat(body(generate(u, Map.of("language", "it"), 400)).get("message").asText()).contains("annuncio");
        generate(u, Map.of("language", "fr", "notes", "x"), 400);
        generate(u, Map.of("notes", "x".repeat(501)), 400);
        generate(u, Map.of("adId", 999999999L), 404);
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void laVersioneSiGeneraSiCifraESegnalaINumeriNuoviEIlNomeNonViaggia() throws Exception {
        Login u = ready();
        long adId = ad(u, "Sviluppatore Java", "Acme");

        JsonNode v = body(generate(u, Map.of("adId", adId, "language", "it", "notes", "Metti in evidenza SQL"), 201));
        assertThat(v.get("source").asText()).isEqualTo("AI");
        assertThat(v.get("title").asText()).isEqualTo("CV per Sviluppatore Java - Acme");
        assertThat(v.get("content").asText()).isEqualTo(TAILORED);
        assertThat(v.get("adTitle").asText()).isEqualTo("Sviluppatore Java");
        assertThat(v.get("edited").asBoolean()).isFalse();
        assertThat(v.get("report").get("changes").get(0).asText()).isEqualTo("Spostato SQL in alto");
        assertThat(v.get("report").get("gaps").get(0).asText()).isEqualTo("Kubernetes");
        // "dal 2015" non è nel CV né nelle indicazioni: da controllare
        assertThat(v.get("report").get("warnings")).hasSize(1);
        assertThat(v.get("report").get("warnings").get(0).asText()).isEqualTo("2015");

        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).contains("<documento nome=\"annuncio\">", "Sviluppatore Java", "<documento nome=\"cv\">", "Candidato Prova", "Metti in evidenza SQL");
        assertThat(p.system()).contains("Non inventare").contains("Regole di sicurezza");
        assertThat(p.system() + p.user()).doesNotContain("Mario").doesNotContain("Rossi").doesNotContain(u.username());

        String stored = jdbc.queryForObject("SELECT content_encrypted FROM cv_versions WHERE id = ?", String.class, v.get("id").asLong());
        String report = jdbc.queryForObject("SELECT report_encrypted FROM cv_versions WHERE id = ?", String.class, v.get("id").asLong());
        assertThat(stored).startsWith("v2:").doesNotContain("Sviluppatore").doesNotContain("Candidato");
        assertThat(report).doesNotContain("Kubernetes");
        assertThat(jdbc.queryForObject("SELECT purpose FROM ai_usage WHERE user_id = ? ORDER BY id DESC LIMIT 1", String.class, u.id())).isEqualTo("CV_TAILOR");
    }

    @Test
    void senzaAnnuncioBastanoLeIndicazioni() throws Exception {
        Login u = ready();
        JsonNode v = body(generate(u, Map.of("notes", "Taglio più tecnico", "title", "  Versione tecnica  ", "language", "en"), 201));
        assertThat(v.get("title").asText()).isEqualTo("Versione tecnica");
        assertThat(v.get("language").asText()).isEqualTo("en");
        assertThat(v.get("adId").isNull()).isTrue();
        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).doesNotContain("<documento nome=\"annuncio\">").contains("non c'è un annuncio", "Taglio più tecnico");
        assertThat(p.system()).contains("inglese");
    }

    @Test
    void unaRispostaInutilizzabileDaErroreENonRestaInCache() throws Exception {
        Login u = ready();
        long adId = ad(u, "Dev", "Acme");
        fake.reply = p -> "Mi dispiace, non posso.";
        generate(u, Map.of("adId", adId), 502);
        assertThat(fake.prompts).hasSize(1);
        assertThat(body(call(u, get("/api/cv-versions"), 200))).isEmpty();

        fake.reply = p -> answer(TAILORED);
        generate(u, Map.of("adId", adId), 201);
        assertThat(fake.prompts).as("la risposta inutile non era in cache: il servizio è stato richiamato").hasSize(2);
    }

    @Test
    void lePiuVersioniPerLoStessoAnnuncioSonoDistinteEFiltrabili() throws Exception {
        Login u = ready();
        long a1 = ad(u, "Dev Java", "Acme");
        long a2 = ad(u, "Dev React", "Beta");
        generate(u, Map.of("adId", a1), 201);
        generate(u, Map.of("adId", a1), 201);
        generate(u, Map.of("adId", a2), 201);
        assertThat(fake.prompts.get(1).user()).contains("versione numero 2");
        assertThat(body(call(u, get("/api/cv-versions"), 200))).hasSize(3);
        JsonNode filtered = body(call(u, get("/api/cv-versions?adId=" + a1), 200));
        assertThat(filtered).hasSize(2);
        assertThat(filtered.get(0).get("content").isNull()).as("in elenco il testo non c'è").isTrue();
    }

    // ---------- versioni a mano, modifica ----------

    @Test
    void laVersioneAMano() throws Exception {
        Login u = ready();
        JsonNode v = body(call(u, post("/api/cv-versions").contentType(MediaType.APPLICATION_JSON).content("{\"title\":\"Copia\"}"), 201));
        assertThat(v.get("source").asText()).isEqualTo("MANUAL");
        assertThat(v.get("content").asText()).contains("Candidato Prova", "Sviluppatore Java");
        assertThat(v.get("report").isNull()).isTrue();
        assertThat(fake.prompts).isEmpty();

        JsonNode w = body(call(u, post("/api/cv-versions").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("title", "Mio", "content", "* Java\n* SQL"))), 201));
        assertThat(w.get("content").asText()).isEqualTo("- Java\n- SQL");

        Login empty = newUser("A", "B");
        call(empty, post("/api/cv-versions").contentType(MediaType.APPLICATION_JSON).content("{}"), 400);
    }

    @Test
    void laModificaSalvaTitoloETestoESegnaLeVersioniDellIaComeModificate() throws Exception {
        Login u = ready();
        JsonNode v = body(generate(u, Map.of("notes", "x"), 201));
        long id = v.get("id").asLong();

        JsonNode same = body(putVersion(u, id, Map.of("title", "Nuovo titolo", "content", TAILORED), 200));
        assertThat(same.get("title").asText()).isEqualTo("Nuovo titolo");
        assertThat(same.get("edited").asBoolean()).as("solo il titolo è cambiato").isFalse();

        JsonNode edited = body(putVersion(u, id, Map.of("content", TAILORED + "\n- Git"), 200));
        assertThat(edited.get("edited").asBoolean()).isTrue();
        assertThat(edited.get("content").asText()).endsWith("- Git");
        assertThat(edited.get("report").get("gaps").get(0).asText()).isEqualTo("Kubernetes");

        putVersion(u, id, Map.of("content", "  "), 400);
        putVersion(u, id, Map.of("title", " ", "content", "testo"), 400);
        putVersion(u, id, Map.of("content", "x".repeat(CvVersionService.MAX_CONTENT_CHARS + 1)), 400);
    }

    // ---------- isolamento, limite, cifratura, annuncio eliminato ----------

    @Test
    void ognunoVedeSoloLeSueVersioni() throws Exception {
        Login a = ready();
        Login b = ready();
        long id = body(generate(a, Map.of("notes", "x"), 201)).get("id").asLong();
        call(b, get("/api/cv-versions/" + id), 404);
        putVersion(b, id, Map.of("content", "x"), 404);
        call(b, delete("/api/cv-versions/" + id), 404);
        call(b, get("/api/cv-versions/" + id + "/export?format=pdf"), 404);
        assertThat(body(call(b, get("/api/cv-versions"), 200))).isEmpty();
        call(a, get("/api/cv-versions/" + id), 200);
    }

    @Test
    void ilTestoCopiatoNellaRigaDiUnAltroUtenteNonSiDecifra() throws Exception {
        Login a = ready();
        Login b = newUser("C", "D");
        long id = body(generate(a, Map.of("notes", "x"), 201)).get("id").asLong();
        long copy = jdbc.queryForObject("""
                INSERT INTO cv_versions (user_id, title, source, content_encrypted)
                VALUES (?, 'copia', 'MANUAL', (SELECT content_encrypted FROM cv_versions WHERE id = ?)) RETURNING id
                """, Long.class, b.id(), id);
        assertThat(body(call(b, get("/api/cv-versions/" + copy), 500)).get("message").asText()).contains("non è più leggibile");
    }

    @Test
    void ilLimiteDiVersioniPerUtente() throws Exception {
        Login u = ready();
        for (int i = 0; i < CvVersionService.MAX_VERSIONS_PER_USER; i++) {
            jdbc.update("INSERT INTO cv_versions (user_id, title, source, content_encrypted) VALUES (?, 'v', 'MANUAL', 'x')", u.id());
        }
        assertThat(body(generate(u, Map.of("notes", "x"), 409)).get("message").asText()).contains("massimo");
        call(u, post("/api/cv-versions").contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"testo\"}"), 409);
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void laVersioneSopravvivePerEliminazioneDellAnnuncio() throws Exception {
        Login u = ready();
        long adId = ad(u, "Dev Java", "Acme");
        long id = body(generate(u, Map.of("adId", adId), 201)).get("id").asLong();
        jdbc.update("DELETE FROM user_ad_states WHERE job_ad_id = ?", adId);
        jdbc.update("DELETE FROM job_ads WHERE id = ?", adId);
        JsonNode v = body(call(u, get("/api/cv-versions/" + id), 200));
        assertThat(v.get("adId").isNull()).isTrue();
        assertThat(v.get("adTitle").asText()).isEqualTo("Dev Java");
        assertThat(v.get("content").asText()).isEqualTo(TAILORED);
    }

    @Test
    void eliminareUnaVersione() throws Exception {
        Login u = ready();
        long id = body(generate(u, Map.of("notes", "x"), 201)).get("id").asLong();
        call(u, delete("/api/cv-versions/" + id), 204);
        call(u, get("/api/cv-versions/" + id), 404);
        call(u, delete("/api/cv-versions/" + id), 404);
    }

    // ---------- esportazione ----------

    @Test
    void esportazioneInDocxEPdf() throws Exception {
        Login u = ready();
        long id = body(generate(u, Map.of("adId", ad(u, "Dev/Java", "Acme"), "title", "CV per Acme: Java"), 201)).get("id").asLong();

        MvcResult docx = call(u, get("/api/cv-versions/" + id + "/export?format=docx"), 200);
        assertThat(docx.getResponse().getContentType()).isEqualTo("application/vnd.openxmlformats-officedocument.wordprocessingml.document");
        assertThat(docx.getResponse().getHeader("Content-Disposition")).contains("attachment").contains("CV per Acme Java.docx");
        String xml = null;
        try (ZipInputStream zip = new ZipInputStream(new ByteArrayInputStream(docx.getResponse().getContentAsByteArray()))) {
            ZipEntry e;
            while ((e = zip.getNextEntry()) != null) if (e.getName().equals("word/document.xml")) xml = new String(zip.readAllBytes(), StandardCharsets.UTF_8);
        }
        assertThat(xml).contains("Candidato Prova", "Spring Boot e PostgreSQL");

        MvcResult pdf = call(u, get("/api/cv-versions/" + id + "/export?format=PDF"), 200);
        assertThat(pdf.getResponse().getContentType()).isEqualTo("application/pdf");
        assertThat(pdf.getResponse().getHeader("Content-Disposition")).contains("CV per Acme Java.pdf");
        try (PDDocument doc = Loader.loadPDF(pdf.getResponse().getContentAsByteArray())) {
            assertThat(new PDFTextStripper().getText(doc)).contains("Candidato Prova", "COMPETENZE");
        }

        call(u, get("/api/cv-versions/" + id + "/export?format=odt"), 400);
        call(u, get("/api/cv-versions/" + id + "/export"), 400);
    }

    @Test
    void senzaAccessoNienteFunziona() throws Exception {
        mvc.perform(get("/api/cv-versions")).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/cv-versions/generate").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }
}
