package com.jobfinder.evaluation;

import com.jobfinder.ai.AiCompletion;
import com.jobfinder.ai.AiPrompt;
import com.jobfinder.ai.AiProvider;
import com.jobfinder.candidate.CvFixtures;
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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Valutazione del CV su un PostgreSQL vero, con un provider finto "esterno" che registra i prompt ricevuti:
 * consenso, contenuto inviato (solo l'annuncio), requisiti inventati scartati, copertura con prova, cifratura, isolamento tra utenti e sopravvivenza alla pulizia degli annunci.
 */
@SpringBootTest(properties = {"app.ai.provider=fake", "app.ai.daily-limit-per-user=100", "app.ai.monthly-budget-usd=0"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@Import(EvaluationIntegrationTest.FakeConfig.class)
class EvaluationIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";
    private static final String EXCERPT = "Requisiti: ottima conoscenza di Java e Spring Boot. Esperienza con Kubernetes in produzione. Gradita conoscenza di React.";
    private static final String REQUIREMENTS = """
            {"requirements":[
              {"label":"Java e Spring Boot","type":"MUST","terms":["Java","Spring Boot"],"quote":"ottima conoscenza di Java e Spring Boot"},
              {"label":"Kubernetes","type":"MUST","terms":["Kubernetes","K8s"],"quote":"Esperienza con Kubernetes in produzione"},
              {"label":"React","type":"NICE","terms":["React","ReactJS"],"quote":"Gradita conoscenza di React"},
              {"label":"Cloud AWS","type":"MUST","terms":["AWS"],"quote":"esperienza su cloud AWS certificata"}]}""";
    
    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Provider finto: registra i prompt e risponde con l'elenco dei requisiti, con una citazione inventata di proposito. */
    static class FakeProvider implements AiProvider {
        final List<AiPrompt> prompts = new ArrayList<>();
        volatile Function<AiPrompt, String> reply = p -> REQUIREMENTS;
        @Override public String id() { return "fake"; }
        @Override public boolean available() { return true; }
        @Override public boolean external() { return true; }
        @Override public String model() { return "fake-model"; }
        @Override public synchronized AiCompletion complete(AiPrompt prompt, int max) {
            prompts.add(prompt);
            return new AiCompletion(reply.apply(prompt), "fake-model", 1000, 300);
        }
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
    }

    // ---------- utilità ----------

    private record Login(String username, String bearer, long id) {}

    private Login newUser() throws Exception {
        String name = "evl" + UUID.randomUUID().toString().substring(0, 8);
        User u = new User();
        u.setUsername(name);
        u.setEmail(name + "@example.com");
        u.setPassword(encoder.encode(PASSWORD));
        u.setRole(Role.USER);
        u.setFirstName("Mario");
        u.setLastName("Rossi");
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

    /** Annuncio salvato dall'utente, quindi visibile a lui e a nessun altro. */
    private long ad(Login owner, String title, String company) {
        return ad(owner, title, company, EXCERPT);
    }

    private long ad(Login owner, String title, String company, String excerpt) {
        long adId = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, ?, 'Milano', ?) RETURNING id
                """, Long.class, title, company, excerpt);
        jdbc.update("INSERT INTO user_ad_states (user_id, job_ad_id, saved) VALUES (?, ?, TRUE)", owner.id(), adId);
        return adId;
    }

    private MvcResult evaluate(Login l, Object adId, int expected) throws Exception {
        Map<String, Object> req = adId == null ? Map.of() : Map.of("adId", adId);
        return mvc.perform(post("/api/evaluations").header("Authorization", auth(l)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(req))).andExpect(status().is(expected)).andReturn();
    }

    private MvcResult request(Login l, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, int expected) throws Exception {
        return mvc.perform(b.header("Authorization", auth(l))).andExpect(status().is(expected)).andReturn();
    }

    // ---------- valutazione ----------

    private JsonNode req(JsonNode ev, String label) {
        for (JsonNode r : ev.get("result").get("requirements")) {
            if (r.get("label").asText().equals(label)) return r;
        }
        throw new AssertionError("Requisito non trovato: " + label);
    }

    @Test
    void senzaConsensoNienteLasciaIlPortale() throws Exception {
        Login u = newUser();
        uploadCv(u, "Mario");
        MvcResult r = evaluate(u, ad(u, "Dev Java", "Acme"), 403);
        assertThat(body(r).get("message").asText()).contains("acconsentire");
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void senzaCvNonSiValuta() throws Exception {
        Login u = newUser();
        consent(u);
        MvcResult r = evaluate(u, ad(u, "Dev Java", "Acme"), 400);
        assertThat(body(r).get("message").asText()).contains("CV");
        assertThat(fake.prompts).isEmpty();
        evaluate(u, null, 400);   // manca l'annuncio
    }

    @Test
    void laValutazioneMostraCosaCopreIlCvConLaProvaECosaManca() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Candidato Prova");
        long adId = ad(u, "Sviluppatore Java", "Acme");

        JsonNode ev = body(evaluate(u, adId, 201));
        assertThat(ev.get("adTitle").asText()).isEqualTo("Sviluppatore Java");
        assertThat(ev.get("cvFilename").asText()).isEqualTo("cv.pdf");
        assertThat(ev.get("cached").asBoolean()).isFalse();

        JsonNode java = req(ev, "Java e Spring Boot");
        assertThat(java.get("status").asText()).isEqualTo("COVERED");
        assertThat(java.get("matchedTerm").asText()).isEqualTo("Java");
        assertThat(java.get("cvSnippet").asText()).contains("Java");
        assertThat(java.get("quote").asText()).isEqualTo("ottima conoscenza di Java e Spring Boot");

        JsonNode kube = req(ev, "Kubernetes");
        assertThat(kube.get("status").asText()).isEqualTo("MISSING");
        assertThat(kube.get("cvSnippet").isNull()).isTrue();
        assertThat(req(ev, "React").get("status").asText()).isEqualTo("COVERED");

        // il requisito con la citazione inventata non entra nel risultato, ma il fatto è dichiarato
        for (JsonNode r : ev.get("result").get("requirements")) assertThat(r.get("label").asText()).isNotEqualTo("Cloud AWS");
        assertThat(ev.get("result").get("droppedRequirements").asInt()).isEqualTo(1);

        JsonNode sum = ev.get("result").get("summary");
        assertThat(sum.get("mustTotal").asInt()).isEqualTo(2);
        assertThat(sum.get("mustCovered").asInt()).isEqualTo(1);
        assertThat(sum.get("mustMissing").asInt()).isEqualTo(1);
        assertThat(sum.get("niceTotal").asInt()).isEqualTo(1);
        assertThat(sum.get("niceCovered").asInt()).isEqualTo(1);
        assertThat(ev.get("mustTotal").asInt()).isEqualTo(2);
        assertThat(ev.get("mustCovered").asInt()).isEqualTo(1);

        // il consiglio sul requisito mancante nasce dalla frase dell'annuncio
        JsonNode sug = null;
        for (JsonNode s : ev.get("result").get("suggestions")) if (s.get("kind").asText().equals("MISSING_MUST")) sug = s;
        assertThat(sug).isNotNull();
        assertThat(sug.get("title").asText()).isEqualTo("Kubernetes");
        assertThat(sug.get("adQuote").asText()).isEqualTo("Esperienza con Kubernetes in produzione");
        assertThat(sug.get("text").asText()).contains("non scriverlo");

        // la leggibilità è inclusa e il CV di prova, minuscolo, ha dei problemi dichiarati con evidenza
        JsonNode read = ev.get("result").get("readability");
        assertThat(read.get("checks").size()).isGreaterThan(5);
        assertThat(ev.get("readWarn").asInt() + ev.get("readFail").asInt()).isPositive();
        assertThat(ev.get("result").get("adTextChars").asInt()).isPositive();
    }

    @Test
    void alServizioDiIaVaSoloLAnnuncioMaiIlCvNeIlNome() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Candidato Segreto");
        mvc.perform(put("/api/candidate/profile").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"headline\":\"Profilo riservato\",\"skills\":[\"Kubernetes\"]}")).andExpect(status().isOk());
        evaluate(u, ad(u, "Sviluppatore Java", "Acme"), 201);

        assertThat(fake.prompts).hasSize(1);
        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).contains("<documento nome=\"annuncio\">", "Sviluppatore Java", "Kubernetes in produzione")
                .doesNotContain("<documento nome=\"cv\">").doesNotContain("<documento nome=\"profilo\">")
                .doesNotContain("Candidato Segreto").doesNotContain("Profilo riservato");
        assertThat(p.system()).contains("Regole di sicurezza").contains("COPIATA IDENTICA");
        assertThat(p.system() + p.user()).doesNotContain(u.username());
    }

    @Test
    void unRequisitoSoloNelProfiloVieneSegnalatoComeTale() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        mvc.perform(put("/api/candidate/profile").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"headline\":\"Dev\",\"skills\":[\"Kubernetes\",\"Java\"]}")).andExpect(status().isOk());
        JsonNode ev = body(evaluate(u, ad(u, "Sviluppatore Java", "Acme"), 201));
        JsonNode kube = req(ev, "Kubernetes");
        assertThat(kube.get("status").asText()).isEqualTo("IN_PROFILE");
        assertThat(kube.get("profileSnippet").asText()).contains("Kubernetes");
        assertThat(kube.get("cvSnippet").isNull()).isTrue();
        assertThat(ev.get("result").get("summary").get("mustInProfile").asInt()).isEqualTo(1);
        boolean found = false;
        for (JsonNode s : ev.get("result").get("suggestions")) {
            if (s.get("kind").asText().equals("IN_PROFILE")) {
                found = true;
                assertThat(s.get("text").asText()).contains("anche nel CV");
            }
        }
        assertThat(found).isTrue();
    }

    @Test
    void siLeggeLaDescrizioneCompletaSeIlPortaleLaHa() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        // l'estratto non contiene il requisito: sta solo nella descrizione completa
        long adId = ad(u, "Sviluppatore Java", "Acme", "Cerchiamo uno sviluppatore.");
        jdbc.update("UPDATE job_ads SET description_full = ? WHERE id = ?",
                "Cerchiamo uno sviluppatore. " + EXCERPT + " ".repeat(2) + "x".repeat(10), adId);

        JsonNode ev = body(evaluate(u, adId, 201));
        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).contains("Descrizione:\n").doesNotContain("Descrizione (estratto)").contains("Kubernetes in produzione");
        assertThat(req(ev, "Kubernetes").get("quote").asText()).isEqualTo("Esperienza con Kubernetes in produzione");
    }

    @Test
    void senzaDescrizioneCompletaSiUsaLEstratto() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        evaluate(u, ad(u, "Sviluppatore Java", "Acme"), 201);
        assertThat(fake.prompts.get(0).user()).contains("Descrizione (estratto):");
    }

    @Test
    void ilTestoLettoDellaDescrizioneCompletaHaUnTetto() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Sviluppatore Java", "Acme");
        // il requisito è oltre il tetto: non arriva al modello, quindi nemmeno nelle citazioni valide
        jdbc.update("UPDATE job_ads SET description_full = ? WHERE id = ?",
                EXCERPT + " " + "riempitivo ".repeat(1000) + " Richiesta conoscenza di Terraform", adId);
        evaluate(u, adId, 201);
        String sent = fake.prompts.get(0).user();
        assertThat(sent).contains("Kubernetes in produzione").doesNotContain("Terraform");
        assertThat(sent.length()).isLessThan(EvaluationPrompts.MAX_DESCRIPTION_CHARS + 600);
    }

    @Test
    void unAliasDelleCompetenzeFaTrovareIlRequisitoNelProfilo() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        mvc.perform(put("/api/candidate/profile").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"headline\":\"Dev\",\"skills\":[\"Orchestrazione container | Kubernetes\"]}")).andExpect(status().isOk());
        JsonNode ev = body(evaluate(u, ad(u, "Sviluppatore Java", "Acme"), 201));
        assertThat(req(ev, "Kubernetes").get("status").asText()).isEqualTo("IN_PROFILE");
        // al servizio di IA non va nulla del profilo, alias compresi
        assertThat(fake.prompts.get(0).user()).doesNotContain("Orchestrazione");
    }

    @Test
    void rivalutareLoStessoAnnuncioSostituisceLaValutazioneEUsaLaCache() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Sviluppatore Java", "Acme");
        long first = body(evaluate(u, adId, 201)).get("id").asLong();
        JsonNode second = body(evaluate(u, adId, 201));
        assertThat(second.get("cached").asBoolean()).isTrue();
        assertThat(fake.prompts).hasSize(1);   // la seconda volta nessuna nuova chiamata
        assertThat(second.get("id").asLong()).isNotEqualTo(first);
        JsonNode all = body(request(u, get("/api/evaluations").param("adId", String.valueOf(adId)), 200));
        assertThat(all).hasSize(1);
        assertThat(all.get(0).get("result").isNull()).isTrue();   // in elenco non c'è il dettaglio
        request(u, get("/api/evaluations/" + first), 404);
    }

    @Test
    void ilRisultatoNelDatabaseECifratoEUnaCopiaAltrui() throws Exception {
        Login u = newUser();
        Login other = newUser();
        consent(u);
        uploadCv(u, "Mario");
        long id = body(evaluate(u, ad(u, "Sviluppatore Java", "Acme"), 201)).get("id").asLong();
        String stored = jdbc.queryForObject("SELECT result_encrypted FROM cv_evaluations WHERE id = ?", String.class, id);
        assertThat(stored).startsWith("v2:").doesNotContain("Kubernetes").doesNotContain("Java");

        long copy = jdbc.queryForObject("""
                INSERT INTO cv_evaluations (user_id, job_ad_id, result_encrypted, provider, prompt_version)
                VALUES (?, NULL, (SELECT result_encrypted FROM cv_evaluations WHERE id = ?), 'fake', 'v1') RETURNING id
                """, Long.class, other.id(), id);
        MvcResult r = request(other, get("/api/evaluations/" + copy), 500);
        assertThat(body(r).get("message").asText()).contains("non è più leggibile");
    }

    @Test
    void unAltroUtenteNonVedeLaValutazioneNeLAnnuncio() throws Exception {
        Login u = newUser();
        Login other = newUser();
        consent(u);
        consent(other);
        uploadCv(u, "Mario");
        uploadCv(other, "Luca");
        long adId = ad(u, "Sviluppatore Java", "Acme");
        evaluate(other, adId, 404);
        long id = body(evaluate(u, adId, 201)).get("id").asLong();
        request(other, get("/api/evaluations/" + id), 404);
        request(other, delete("/api/evaluations/" + id), 404);
        assertThat(body(request(other, get("/api/evaluations"), 200))).isEmpty();
        assertThat(body(request(u, get("/api/evaluations"), 200))).hasSize(1);
        request(u, delete("/api/evaluations/" + id), 204);
        assertThat(body(request(u, get("/api/evaluations"), 200))).isEmpty();
    }

    @Test
    void annuncioSenzaRequisitiERispostaIllegibileNonSalvanoNulla() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Commesso", "Acme", "Cerchiamo una persona motivata per il negozio.");
        fake.reply = p -> "{\"requirements\":[]}";
        MvcResult r = evaluate(u, adId, 422);
        assertThat(body(r).get("message").asText()).contains("requisiti");

        long adId2 = ad(u, "Commesso 2", "Acme", "Altro annuncio con testo diverso per evitare la cache.");
        fake.reply = p -> "non sono in grado di rispondere";
        evaluate(u, adId2, 502);
        fake.reply = p -> REQUIREMENTS;
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cv_evaluations WHERE user_id = ?", Integer.class, u.id())).isZero();
    }

    @Test
    void laValutazioneSopravvivealLaPuliziaDegliAnnunci() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Sviluppatore Java", "Acme");
        long id = body(evaluate(u, adId, 201)).get("id").asLong();
        jdbc.update("DELETE FROM job_ads WHERE id = ?", adId);
        JsonNode ev = body(request(u, get("/api/evaluations/" + id), 200));
        assertThat(ev.get("adId").isNull()).isTrue();
        assertThat(ev.get("adTitle").asText()).isEqualTo("Sviluppatore Java");
        assertThat(ev.get("result").get("requirements")).isNotEmpty();
    }

    @Test
    void laLeggibilitaNonRichiedeIaNeConsenso() throws Exception {
        Login u = newUser();
        request(u, get("/api/evaluations/readability"), 404);   // nessun CV
        uploadCv(u, "Mario");
        JsonNode r = body(request(u, get("/api/evaluations/readability"), 200));
        assertThat(r.get("filename").asText()).isEqualTo("cv.pdf");
        assertThat(r.get("report").get("checks").size()).isGreaterThan(5);
        assertThat(r.get("report").get("checks").get(0).get("id").asText()).isEqualTo("format");
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void cancellandoIDatiDelCandidatoSiCancellanoLeValutazioni() throws Exception {
        Login u = newUser();
        consent(u);
        uploadCv(u, "Mario");
        evaluate(u, ad(u, "Sviluppatore Java", "Acme"), 201);
        request(u, delete("/api/candidate"), 204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM cv_evaluations WHERE user_id = ?", Integer.class, u.id())).isZero();
    }
}
