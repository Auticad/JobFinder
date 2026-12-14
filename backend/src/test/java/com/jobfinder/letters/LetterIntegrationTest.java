package com.jobfinder.letters;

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
 * Lettere e bozza del profilo su un PostgreSQL vero, con un provider finto "esterno" che registra i prompt ricevuti:
 * consenso, contenuto inviato (e non inviato), cifratura, modifica, isolamento tra utenti e sopravvivenza alla pulizia degli annunci.
 */
@SpringBootTest(properties = {"app.ai.provider=fake", "app.ai.daily-limit-per-user=100", "app.ai.monthly-budget-usd=0"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@Import(LetterIntegrationTest.FakeConfig.class)
class LetterIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";
    private static final String LETTER = "Gentile team di Acme,\n\nsono interessato alla posizione.\n\nCordiali saluti\n[NOME]";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Provider finto: registra i prompt e risponde con una lettera o con un JSON, a seconda dello scopo. */
    static class FakeProvider implements AiProvider {
        final List<AiPrompt> prompts = new ArrayList<>();
        volatile Function<AiPrompt, String> reply = p -> p.system().contains("oggetto JSON")
                ? "{\"headline\":\"Sviluppatore Java\",\"summary\":\"Esperienza backend.\",\"skills\":[\"Java\",\"SQL\"],\"yearsExperience\":4}"
                : LETTER;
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

    private Login newUser(String first, String last) throws Exception {
        String name = "let" + UUID.randomUUID().toString().substring(0, 8);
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

    /** Annuncio salvato dall'utente, quindi visibile a lui e a nessun altro. */
    private long ad(Login owner, String title, String company) {
        long adId = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, ?, 'Milano', 'Cerchiamo uno sviluppatore Java con SQL') RETURNING id
                """, Long.class, title, company);
        jdbc.update("INSERT INTO user_ad_states (user_id, job_ad_id, saved) VALUES (?, ?, TRUE)", owner.id(), adId);
        return adId;
    }

    private MvcResult generate(Login l, Map<String, Object> req, int expected) throws Exception {
        return mvc.perform(post("/api/letters").header("Authorization", auth(l)).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(req))).andExpect(status().is(expected)).andReturn();
    }

    private MvcResult request(Login l, org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder b, int expected) throws Exception {
        return mvc.perform(b.header("Authorization", auth(l))).andExpect(status().is(expected)).andReturn();
    }

    // ---------- lettere ----------

    @Test
    void senzaConsensoNienteLasciaIlPortale() throws Exception {
        Login u = newUser("Mario", "Rossi");
        uploadCv(u, "Mario");
        long adId = ad(u, "Dev Java", "Acme");
        MvcResult r = generate(u, Map.of("adId", adId), 403);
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
    void laLetteraSiGeneraSiCifraEIlNomeNonViaggiaVersoIlServizio() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Candidato Prova");
        long adId = ad(u, "Sviluppatore Java", "Acme");

        JsonNode l = body(generate(u, Map.of("adId", adId, "language", "it", "tone", "DIRECT", "notes", "Parla di SQL"), 201));
        assertThat(l.get("content").asText()).startsWith("Gentile team di Acme").endsWith("Mario Rossi");
        assertThat(l.get("adTitle").asText()).isEqualTo("Sviluppatore Java");
        assertThat(l.get("fromCv").asBoolean()).isTrue();
        assertThat(l.get("edited").asBoolean()).isFalse();

        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).contains("<documento nome=\"annuncio\">", "Sviluppatore Java", "<documento nome=\"cv\">",
                "Candidato Prova", "Parla di SQL");
        assertThat(p.system()).contains("diretto e concreto").contains("Regole di sicurezza");
        assertThat(p.system() + p.user()).doesNotContain("Mario").doesNotContain("Rossi").doesNotContain(u.username());

        String stored = jdbc.queryForObject("SELECT content_encrypted FROM generated_letters WHERE id = ?", String.class, l.get("id").asLong());
        assertThat(stored).startsWith("v2:").doesNotContain("Gentile").doesNotContain("Acme");
    }

    @Test
    void laLetteraLeggeLaDescrizioneCompletaConUnTettoESenzaEssaUsaLEstratto() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Candidato Prova");
        long adId = ad(u, "Sviluppatore Java", "Acme");
        // senza descrizione completa: si legge l'estratto
        generate(u, Map.of("adId", adId, "language", "it", "tone", "DIRECT"), 201);
        assertThat(fake.prompts.get(0).user()).contains("Descrizione (estratto)").contains("uno sviluppatore Java con SQL");

        // con la descrizione completa: si legge quella, fino al tetto
        String full = "Requisito iniziale Kubernetes in produzione. " + "riempitivo ".repeat(900) + " Dettaglio finale Terraform";
        jdbc.update("UPDATE job_ads SET description_full = ? WHERE id = ?", full, adId);
        generate(u, Map.of("adId", adId, "language", "it", "tone", "DIRECT", "notes", "seconda"), 201);
        String user = fake.prompts.get(1).user();
        assertThat(user).contains("Descrizione:\n").contains("Kubernetes in produzione").doesNotContain("Descrizione (estratto)")
                .doesNotContain("Terraform");
    }

    @Test
    void senzaNomeNelProfiloRestaUnSegnaposto() throws Exception {
        Login u = newUser(null, null);
        consent(u);
        uploadCv(u, "Anonimo");
        JsonNode l = body(generate(u, Map.of("adId", ad(u, "Dev", "Acme")), 201));
        assertThat(l.get("content").asText()).endsWith("[Nome e cognome]");
    }

    @Test
    void ilProfiloBastaAncheSenzaCvEIlCvDiUnAltroNonViaggia() throws Exception {
        Login u = newUser("Anna", "Verdi");
        Login other = newUser("Luca", "Neri");
        consent(u);
        uploadCv(other, "CvSegretoDiLuca");
        mvc.perform(put("/api/candidate/profile").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"headline\":\"Analista dati\",\"skills\":[\"SQL\"],\"desiredLocations\":[\"Torino\"],\"remotePreference\":\"REMOTE\"}"))
                .andExpect(status().isOk());
        JsonNode l = body(generate(u, Map.of("adId", ad(u, "Analista", "Beta")), 201));
        assertThat(l.get("fromCv").asBoolean()).isFalse();
        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).contains("<documento nome=\"profilo\">", "Analista dati", "SQL")
                .doesNotContain("CvSegretoDiLuca").doesNotContain("<documento nome=\"cv\">")
                .doesNotContain("Torino");   // le preferenze non partono
    }

    @Test
    void unAltroUtenteNonVedeIlTuoAnnuncioNeLaTuaLettera() throws Exception {
        Login u = newUser("Mario", "Rossi");
        Login other = newUser("Luca", "Neri");
        consent(u);
        consent(other);
        uploadCv(u, "Mario");
        uploadCv(other, "Luca");
        long adId = ad(u, "Dev", "Acme");
        generate(other, Map.of("adId", adId), 404);

        long letterId = body(generate(u, Map.of("adId", adId), 201)).get("id").asLong();
        request(other, get("/api/letters/" + letterId), 404);
        request(other, put("/api/letters/" + letterId).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"hack\"}"), 404);
        request(other, delete("/api/letters/" + letterId), 404);
        assertThat(body(request(other, get("/api/letters"), 200))).isEmpty();
        assertThat(body(request(u, get("/api/letters"), 200))).hasSize(1);
    }

    @Test
    void rigenerareProponeUnaVersioneDiversaELElencoLeTieneTutte() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Dev", "Acme");
        generate(u, Map.of("adId", adId), 201);
        generate(u, Map.of("adId", adId), 201);
        assertThat(fake.prompts.get(0).user()).doesNotContain("versione numero");
        assertThat(fake.prompts.get(1).user()).contains("versione numero 2");
        JsonNode all = body(request(u, get("/api/letters").param("adId", String.valueOf(adId)), 200));
        assertThat(all).hasSize(2);
        assertThat(all.get(0).get("content").isNull()).isTrue();   // in elenco non c'è il testo
    }

    @Test
    void laRispostaConRecintiDiCodiceVieneRipulita() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        fake.reply = p -> "```\nCiao Acme\n\nSaluti\n[NOME]\n```";
        JsonNode l = body(generate(u, Map.of("adId", ad(u, "Dev", "Acme")), 201));
        assertThat(l.get("content").asText()).isEqualTo("Ciao Acme\n\nSaluti\nMario Rossi");
        fake.reply = new FakeProvider().reply;
    }

    @Test
    void laModificaSiSalvaEVieneSegnalata() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        long id = body(generate(u, Map.of("adId", ad(u, "Dev", "Acme")), 201)).get("id").asLong();

        JsonNode edited = body(request(u, put("/api/letters/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("content", "Testo   mio\n\n\n\nfine"))), 200));
        assertThat(edited.get("content").asText()).isEqualTo("Testo   mio\n\nfine");
        assertThat(edited.get("edited").asBoolean()).isTrue();
        assertThat(body(request(u, get("/api/letters/" + id), 200)).get("content").asText()).contains("fine");

        request(u, put("/api/letters/" + id).contentType(MediaType.APPLICATION_JSON).content("{\"content\":\"   \"}"), 400);
        request(u, put("/api/letters/" + id).contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("content", "a".repeat(8001)))), 400);
    }

    @Test
    void datiNonValidiSonoRifiutati() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Dev", "Acme");
        generate(u, Map.of("language", "it"), 400);                                // manca l'annuncio
        generate(u, Map.of("adId", adId, "language", "fr"), 400);
        generate(u, Map.of("adId", adId, "tone", "SGARBATO"), 400);
        generate(u, Map.of("adId", adId, "notes", "x".repeat(501)), 400);
        generate(u, Map.of("adId", 999999999L), 404);
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void laLetteraSopravvivealLaPuliziaDegliAnnunci() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Dev Java", "Acme");
        long id = body(generate(u, Map.of("adId", adId), 201)).get("id").asLong();
        jdbc.update("DELETE FROM job_ads WHERE id = ?", adId);
        JsonNode l = body(request(u, get("/api/letters/" + id), 200));
        assertThat(l.get("adId").isNull()).isTrue();
        assertThat(l.get("adTitle").asText()).isEqualTo("Dev Java");
        assertThat(l.get("content").asText()).contains("Acme");
    }

    @Test
    void unaLetteraCopiataNellaRigaDiUnAltroUtenteNonSiDecifra() throws Exception {
        Login u = newUser("Mario", "Rossi");
        Login other = newUser("Luca", "Neri");
        consent(u);
        uploadCv(u, "Mario");
        long adId = ad(u, "Dev", "Acme");
        long id = body(generate(u, Map.of("adId", adId), 201)).get("id").asLong();
        long otherId = jdbc.queryForObject("""
                INSERT INTO generated_letters (user_id, job_ad_id, content_encrypted, provider, prompt_version)
                VALUES (?, NULL, (SELECT content_encrypted FROM generated_letters WHERE id = ?), 'fake', 'v1') RETURNING id
                """, Long.class, other.id(), id);
        MvcResult r = request(other, get("/api/letters/" + otherId), 500);
        assertThat(body(r).get("message").asText()).contains("non è più leggibile");
    }

    @Test
    void eliminareLaLetteraLaCancella() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        long id = body(generate(u, Map.of("adId", ad(u, "Dev", "Acme")), 201)).get("id").asLong();
        request(u, delete("/api/letters/" + id), 204);
        request(u, get("/api/letters/" + id), 404);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM generated_letters WHERE id = ?", Integer.class, id)).isZero();
    }

    // ---------- bozza del profilo ----------

    @Test
    void laBozzaServeUnCvEIlConsenso() throws Exception {
        Login u = newUser("Mario", "Rossi");
        request(u, post("/api/candidate/profile/draft"), 400);   // niente CV
        uploadCv(u, "Mario");
        request(u, post("/api/candidate/profile/draft"), 403);   // niente consenso
        assertThat(fake.prompts).isEmpty();
    }

    @Test
    void laBozzaNonSalvaNullaENonToccaLePreferenze() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario Bianchi");
        mvc.perform(put("/api/candidate/profile").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"headline\":\"Mio\",\"desiredLocations\":[\"Monza\"],\"remotePreference\":\"HYBRID\"}")).andExpect(status().isOk());

        JsonNode d = body(request(u, post("/api/candidate/profile/draft"), 200));
        assertThat(d.get("headline").asText()).isEqualTo("Sviluppatore Java");
        assertThat(d.get("skills")).hasSize(2);
        assertThat(d.get("yearsExperience").asInt()).isEqualTo(4);
        assertThat(d.get("cvFilename").asText()).isEqualTo("cv.pdf");
        assertThat(d.has("desiredLocations")).isFalse();
        assertThat(d.has("remotePreference")).isFalse();

        AiPrompt p = fake.prompts.get(0);
        assertThat(p.user()).contains("<documento nome=\"cv\">", "Mario Bianchi");
        assertThat(p.system()).contains("Non riportare indirizzo");

        JsonNode saved = body(request(u, get("/api/candidate/profile"), 200));
        assertThat(saved.get("headline").asText()).isEqualTo("Mio");   // invariato
        assertThat(saved.get("desiredLocations").get(0).asText()).isEqualTo("Monza");
        assertThat(saved.get("remotePreference").asText()).isEqualTo("HYBRID");

        // una seconda richiesta uguale arriva dalla cache: nessuna nuova chiamata
        JsonNode again = body(request(u, post("/api/candidate/profile/draft"), 200));
        assertThat(again.get("cached").asBoolean()).isTrue();
        assertThat(fake.prompts).hasSize(1);
    }

    @Test
    void unaRispostaIllegibileDaUnErrore() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Mario");
        fake.reply = p -> "Non posso aiutarti";
        MvcResult r = request(u, post("/api/candidate/profile/draft"), 502);
        assertThat(body(r).get("message").asText()).contains("bozza leggibile");
        fake.reply = new FakeProvider().reply;
    }

    // ---------- sollecito e ringraziamento ----------

    @Test
    void sollecitoERingraziamentoUsanoIstruzioniProprieESiContanoACoppiaPerTipo() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Candidato Prova");
        long adId = ad(u, "Sviluppatore Java", "Acme");

        JsonNode cover = body(generate(u, Map.of("adId", adId), 201));
        assertThat(cover.get("kind").asText()).isEqualTo("COVER");
        String coverSystem = fake.prompts.get(0).system();

        JsonNode follow = body(generate(u, Map.of("adId", adId, "kind", "FOLLOW_UP", "notes", "Inviata due settimane fa"), 201));
        assertThat(follow.get("kind").asText()).isEqualTo("FOLLOW_UP");
        AiPrompt fp = fake.prompts.get(1);
        assertThat(fp.system()).contains("sollecito").doesNotContain("lettere di presentazione").isNotEqualTo(coverSystem);
        assertThat(fp.user()).contains("messaggio di sollecito", "Inviata due settimane fa").doesNotContain("versione numero");
        assertThat(fp.system() + fp.user()).doesNotContain("Mario").doesNotContain("Rossi");
        assertThat(follow.get("content").asText()).endsWith("Mario Rossi");

        JsonNode thanks = body(generate(u, Map.of("adId", adId, "kind", "thank_you"), 201));
        assertThat(thanks.get("kind").asText()).isEqualTo("THANK_YOU");
        assertThat(fake.prompts.get(2).system()).contains("ringraziamento");

        // una seconda versione dello stesso tipo è la numero 2; un tipo nuovo riparte da 1
        generate(u, Map.of("adId", adId, "kind", "FOLLOW_UP"), 201);
        assertThat(fake.prompts.get(3).user()).contains("versione numero 2");

        // l'elenco riporta il tipo
        JsonNode list = body(request(u, get("/api/letters").param("adId", String.valueOf(adId)), 200));
        List<String> kinds = new ArrayList<>();
        list.forEach(n -> kinds.add(n.get("kind").asText()));
        assertThat(kinds).containsExactlyInAnyOrder("COVER", "FOLLOW_UP", "THANK_YOU", "FOLLOW_UP");
    }

    @Test
    void unTipoNonValidoESenzaTipoLaLetteraDiPresentazione() throws Exception {
        Login u = newUser("Mario", "Rossi");
        consent(u);
        uploadCv(u, "Candidato Prova");
        long adId = ad(u, "Dev", "Acme");
        generate(u, Map.of("adId", adId, "kind", "SPAM"), 400);
        assertThat(fake.prompts).isEmpty();
        assertThat(body(generate(u, Map.of("adId", adId, "kind", ""), 201)).get("kind").asText()).isEqualTo("COVER");
    }
}
