package com.jobfinder.ranking;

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

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Classifica delle offerte su un PostgreSQL vero: ordinamento per punteggio con spiegazione, pesi e preferenze,
 * rispetto di filtri e stati, isolamento tra utenti, uso della descrizione completa, limite di annunci classificati,
 * nessuna chiamata all'IA e cancellazione con i dati del candidato.
 * Il limite è abbassato a 4 annunci per utente: i test con più annunci lo dichiarano.
 */
@SpringBootTest(properties = {"app.ai.provider=none", "app.ranking.max-ads=4"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class RankingIntegrationTest {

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
        String name = "rnk" + UUID.randomUUID().toString().substring(0, 8);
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

    private MvcResult call(Login l, MockHttpServletRequestBuilder b, int expected) throws Exception {
        return mvc.perform(b.header("Authorization", auth(l))).andExpect(status().is(expected)).andReturn();
    }

    private void profile(Login l, List<String> skills, List<String> roles, List<String> zones, String remote) throws Exception {
        Map<String, Object> p = Map.of("headline", "", "summary", "", "experience", "", "skills", skills, "languages", List.of(),
                "desiredRoles", roles, "desiredLocations", zones, "remotePreference", remote);
        call(l, put("/api/candidate/profile").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(p)), 200);
    }

    private MvcResult settings(Login l, Map<String, Object> req, int expected) throws Exception {
        return call(l, put("/api/ranking/settings").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(req)), expected);
    }

    /** Annuncio trovato da un robot dell'utente (quindi visibile solo a lui). Il testo dell'estratto è breve, la descrizione completa lunga. */
    private long ad(Login owner, String title, String location, boolean remote, String excerpt, String full, int daysAgo) {
        long id = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt,
                                     description_full, remote, published_at)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, 'Acme', ?, ?, ?, ?, NOW() - make_interval(days => ?))
                RETURNING id
                """, Long.class, title, location, excerpt, full, remote, daysAgo);
        // come nell'uso reale, l'annuncio arriva da un robot dell'utente
        Long robot = jdbc.query("SELECT id FROM search_robots WHERE user_id = ? LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null, owner.id());
        if (robot == null) {
            robot = jdbc.queryForObject("INSERT INTO search_robots (user_id, name, keywords) VALUES (?, 'Robot di prova', 'x') RETURNING id",
                    Long.class, owner.id());
        }
        jdbc.update("INSERT INTO robot_job_ads (robot_id, job_ad_id) VALUES (?, ?)", robot, id);
        return id;
    }

    private long ad(Login owner, String title, String location, String text, int daysAgo) {
        return ad(owner, title, location, false, text, text, daysAgo);
    }

    private JsonNode ranked(Login l, String extra) throws Exception {
        return body(call(l, get("/api/ads?sort=score&size=20" + extra), 200));
    }

    private static List<String> titles(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("items").forEach(a -> out.add(a.get("title").asText()));
        return out;
    }

    // ---------- impostazioni ----------

    @Test
    void leImpostazioniPartonoDaiValoriPredefinitiESiSalvano() throws Exception {
        Login u = newUser();
        JsonNode s = body(call(u, get("/api/ranking/settings"), 200));
        assertThat(s.get("criteria")).hasSize(8);
        assertThat(s.get("criteria").get(0).get("id").asText()).isEqualTo("SKILLS");
        assertThat(s.get("criteria").get(0).get("weight").asInt()).isEqualTo(5);
        assertThat(s.get("criteria").get(0).get("ready").asBoolean()).isFalse();            // nessuna competenza nel profilo
        assertThat(s.get("criteria").get(0).get("note").asText()).contains("profilo");
        assertThat(s.get("criteria").get(6).get("ready").asBoolean()).isTrue();             // freschezza: sempre pronta
        assertThat(s.get("contractOptions")).hasSize(5);
        assertThat(s.get("maxAds").asInt()).isEqualTo(4);

        profile(u, List.of("Java"), List.of("Backend Developer"), List.of("Milano"), "REMOTE");
        JsonNode saved = body(settings(u, Map.of("weights", Map.of("SKILLS", 1, "SALARY", 0), "wantedContracts", List.of("PERMANENT", "FIXED_TERM"),
                "minSalaryYear", 32000), 200));
        assertThat(saved.get("criteria").get(0).get("weight").asInt()).isEqualTo(1);
        assertThat(saved.get("criteria").get(0).get("ready").asBoolean()).isTrue();         // ora il profilo ha le competenze
        assertThat(saved.get("criteria").get(1).get("weight").asInt()).isEqualTo(4);        // ruolo: non indicato, resta com'era
        assertThat(saved.get("wantedContracts")).hasSize(2);
        assertThat(saved.get("minSalaryYear").asInt()).isEqualTo(32000);
        assertThat(saved.get("profile").get("skills").asInt()).isEqualTo(1);
        assertThat(saved.get("profile").get("remotePreference").asText()).isEqualTo("REMOTE");

        JsonNode again = body(call(u, get("/api/ranking/settings"), 200));
        assertThat(again.get("minSalaryYear").asInt()).isEqualTo(32000);
        assertThat(again.get("criteria").get(5).get("weight").asInt()).isZero();            // stipendio escluso
    }

    @Test
    void leImpostazioniNonValideSiRifiutano() throws Exception {
        Login u = newUser();
        assertThat(body(settings(u, Map.of("weights", Map.of("MAGIA", 3)), 400)).get("message").asText()).contains("sconosciuto");
        assertThat(body(settings(u, Map.of("weights", Map.of("SKILLS", 6)), 400)).get("message").asText()).contains("0 e 5");
        assertThat(body(settings(u, Map.of("weights", Map.of("SKILLS", -1)), 400)).get("message").asText()).contains("0 e 5");
        assertThat(body(settings(u, Map.of("wantedContracts", List.of("ETERNO")), 400)).get("message").asText()).contains("contratto");
        assertThat(body(settings(u, Map.of("minSalaryYear", -5), 400)).get("message").asText()).contains("stipendio");
        Map<String, Integer> allZero = Map.of("SKILLS", 0, "ROLE", 0, "LOCATION", 0, "REMOTE", 0, "CONTRACT", 0, "SALARY", 0, "FRESHNESS", 0);
        assertThat(body(settings(u, Map.of("weights", allZero), 400)).get("message").asText()).contains("almeno un criterio");
        // nulla è stato salvato
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ranking_preferences WHERE user_id = ?", Integer.class, u.id())).isZero();
    }

    @Test
    void leImpostazioniSonoDiChiLeScrive() throws Exception {
        Login a = newUser();
        Login b = newUser();
        settings(a, Map.of("weights", Map.of("SKILLS", 0), "minSalaryYear", 50000), 200);
        JsonNode sb = body(call(b, get("/api/ranking/settings"), 200));
        assertThat(sb.get("criteria").get(0).get("weight").asInt()).isEqualTo(5);
        assertThat(sb.get("minSalaryYear").isNull()).isTrue();
        mvc.perform(get("/api/ranking/settings")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/ads/1/score")).andExpect(status().isUnauthorized());
    }

    // ---------- classifica ----------

    @Test
    void laClassificaOrdinaPerPunteggioEOgniAnnuncioHaLaSpiegazione() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java", "SQL", "Docker"), List.of("Backend Developer"), List.of("Milano"), "ANY");
        settings(u, Map.of("weights", Map.of("SKILLS", 5, "ROLE", 4, "LOCATION", 3, "REMOTE", 0, "CONTRACT", 0, "SALARY", 0, "FRESHNESS", 0)), 200);

        long cuoco = ad(u, "Cuoco di sala", "Milano", "Si cerca cuoco con esperienza.", 1);
        long perfetto = ad(u, "Backend Developer", "Milano", "Stack Java, SQL e Docker.", 20);
        long lontano = ad(u, "Backend Developer", "Palermo", "Stack Java, SQL e Docker.", 2);

        JsonNode page = ranked(u, "");
        assertThat(page.get("items")).hasSize(3);
        assertThat(page.get("items").get(0).get("id").asLong()).isEqualTo(perfetto);
        assertThat(page.get("items").get(1).get("id").asLong()).isEqualTo(lontano);
        assertThat(page.get("items").get(2).get("id").asLong()).isEqualTo(cuoco);
        assertThat(page.get("notRanked").asInt()).isZero();

        JsonNode top = page.get("scores").get(String.valueOf(perfetto));
        assertThat(top.get("score").asInt()).isEqualTo(100);
        assertThat(top.get("evaluated").asInt()).isEqualTo(3);
        assertThat(top.get("active").asInt()).isEqualTo(3);
        assertThat(top.get("method").asText()).isEqualTo("rank-v1");
        JsonNode skills = top.get("components").get(0);
        assertThat(skills.get("criterion").asText()).isEqualTo("SKILLS");
        assertThat(skills.get("evidence").asText()).contains("Java", "SQL", "Docker");

        // lo stesso annuncio, in località sbagliata, perde solo il contributo della zona (3 su 12)
        assertThat(page.get("scores").get(String.valueOf(lontano)).get("score").asInt()).isEqualTo(75);
        JsonNode zona = page.get("scores").get(String.valueOf(lontano)).get("components").get(2);
        assertThat(zona.get("criterion").asText()).isEqualTo("LOCATION");
        assertThat(zona.get("points").asDouble()).isZero();
        assertThat(zona.get("evidence").asText()).contains("Palermo");
    }

    @Test
    void ilDettaglioDiUnAnnuncioDaLaStessaSpiegazioneDellElenco() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java"), List.of("Backend Developer"), List.of("Milano"), "ANY");
        long id = ad(u, "Backend Developer", "Milano", "Java", 3);
        JsonNode inList = ranked(u, "").get("scores").get(String.valueOf(id));
        JsonNode detail = body(call(u, get("/api/ads/" + id + "/score"), 200));
        assertThat(detail).isEqualTo(inList);
        double sum = 0;
        for (JsonNode c : detail.get("components")) if (!c.get("points").isNull()) sum += c.get("points").asDouble();
        assertThat(Math.abs(sum - detail.get("score").asDouble())).isLessThan(0.5);
    }

    @Test
    void cambiareIPesiCambiaLOrdine() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java"), List.of("Cuoco"), List.of(), "ANY");
        ad(u, "Sviluppatore", "Milano", "Si usa Java.", 1);
        ad(u, "Cuoco", "Milano", "Cucina.", 1);

        settings(u, Map.of("weights", Map.of("SKILLS", 5, "ROLE", 1, "LOCATION", 0, "REMOTE", 0, "CONTRACT", 0, "SALARY", 0, "FRESHNESS", 0)), 200);
        assertThat(titles(ranked(u, ""))).containsExactly("Sviluppatore", "Cuoco");
        settings(u, Map.of("weights", Map.of("SKILLS", 1, "ROLE", 5)), 200);
        assertThat(titles(ranked(u, ""))).containsExactly("Cuoco", "Sviluppatore");
    }

    @Test
    void siLeggeLaDescrizioneCompletaNonSoloLEstratto() throws Exception {
        Login u = newUser();
        profile(u, List.of("Kubernetes"), List.of(), List.of(), "ANY");
        settings(u, Map.of("weights", Map.of("ROLE", 0, "LOCATION", 0, "REMOTE", 0, "CONTRACT", 0, "SALARY", 0, "FRESHNESS", 0)), 200);
        long id = ad(u, "Devops", "Milano", false, "Inizio dell'annuncio, senza requisiti.",
                "Inizio dell'annuncio, senza requisiti. ... e infine serve esperienza con Kubernetes in produzione.", 1);
        JsonNode score = ranked(u, "").get("scores").get(String.valueOf(id));
        assertThat(score.get("score").asInt()).isEqualTo(100);   // la competenza compare solo oltre l estratto
    }

    @Test
    void glialiasDelProfiloSiSalvanoESiUsanoNellaSpiegazione() throws Exception {
        Login u = newUser();
        profile(u, List.of("Analisi dati | Power BI | PowerBI", "Basi di dati | T-SQL"), List.of(), List.of(), "ANY");
        JsonNode saved = body(call(u, get("/api/candidate/profile"), 200));
        assertThat(saved.get("skills").get(0).asText()).isEqualTo("Analisi dati | Power BI | PowerBI");
        settings(u, Map.of("weights", Map.of("SKILLS", 5, "ROLE", 0, "LOCATION", 0, "REMOTE", 0, "CONTRACT", 0, "SALARY", 0, "FRESHNESS", 0)), 200);
        long id = ad(u, "Report developer", "Milano", "Sviluppo di report con PowerBI e T-SQL.", 3);

        JsonNode score = body(call(u, get("/api/ads/" + id + "/score"), 200));
        assertThat(score.get("score").asInt()).isEqualTo(100);
        String evidence = score.get("components").get(0).get("evidence").asText();
        assertThat(evidence).contains("Analisi dati", "Basi di dati").contains("come «PowerBI»").contains("come «T-SQL»");
    }

    @Test
    void ilRispettoDeiFiltriEDegliStati() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java"), List.of(), List.of(), "ANY");
        long uno = ad(u, "Dev Java uno", "Milano", "Java", 1);
        long due = ad(u, "Dev Java due", "Roma", "Java", 1);
        long tre = ad(u, "Cuoco", "Milano", "Cucina", 1);

        assertThat(titles(ranked(u, "&location=Milano"))).containsExactly("Dev Java uno", "Cuoco");
        assertThat(titles(ranked(u, "&q=cuoco"))).containsExactly("Cuoco");

        call(u, patch("/api/ads/" + due + "/state").contentType(MediaType.APPLICATION_JSON).content("{\"dismissed\":true}"), 200);
        assertThat(titles(ranked(u, ""))).containsExactlyInAnyOrder("Dev Java uno", "Cuoco");   // lo scartato non compare
        assertThat(titles(ranked(u, "&state=dismissed"))).containsExactly("Dev Java due");
        assertThat(uno + tre).isPositive();
    }

    @Test
    void impaginaSuiRisultatiClassificati() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java"), List.of(), List.of(), "ANY");
        settings(u, Map.of("weights", Map.of("SKILLS", 5, "ROLE", 0, "LOCATION", 0, "REMOTE", 0, "CONTRACT", 0, "SALARY", 0, "FRESHNESS", 0)), 200);
        ad(u, "A", "Milano", "Java", 1);
        ad(u, "B", "Milano", "Cucina", 1);
        ad(u, "C", "Milano", "Java", 1);
        ad(u, "D", "Milano", "Cucina", 1);

        JsonNode p0 = body(call(u, get("/api/ads?sort=score&size=2&page=0"), 200));
        JsonNode p1 = body(call(u, get("/api/ads?sort=score&size=2&page=1"), 200));
        JsonNode p2 = body(call(u, get("/api/ads?sort=score&size=2&page=2"), 200));
        assertThat(p0.get("totalItems").asInt()).isEqualTo(4);
        assertThat(p0.get("totalPages").asInt()).isEqualTo(2);
        assertThat(titles(p0)).containsExactlyInAnyOrder("A", "C");          // i due con Java
        assertThat(titles(p1)).containsExactlyInAnyOrder("B", "D");
        assertThat(p0.get("scores")).hasSize(2);
        assertThat(p2.get("items")).isEmpty();
    }

    @Test
    void oltreIlLimiteSiClassificanoIPiuRecentiESiDichiaraIlResto() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java"), List.of(), List.of(), "ANY");
        // limite 4: i 4 più recenti vengono classificati, i 2 più vecchi (anche se migliori) no
        ad(u, "vecchio con Java 1", "Milano", "Java", 40);
        ad(u, "vecchio con Java 2", "Milano", "Java", 39);
        ad(u, "recente 1", "Milano", "Cucina", 1);
        ad(u, "recente 2", "Milano", "Cucina", 2);
        ad(u, "recente 3", "Milano", "Cucina", 3);
        ad(u, "recente 4", "Milano", "Cucina", 4);

        JsonNode page = ranked(u, "");
        assertThat(page.get("items")).hasSize(4);
        assertThat(page.get("totalItems").asInt()).isEqualTo(4);
        assertThat(page.get("notRanked").asInt()).isEqualTo(2);
        assertThat(titles(page)).noneMatch(t -> t.startsWith("vecchio"));
    }

    @Test
    void nonVedeMaiGliAnnunciDegliAltri() throws Exception {
        Login a = newUser();
        Login b = newUser();
        profile(a, List.of("Java"), List.of(), List.of(), "ANY");
        long suo = ad(a, "Annuncio di A", "Milano", "Java", 1);
        long altrui = ad(b, "Annuncio di B", "Milano", "Java", 1);

        assertThat(titles(ranked(a, ""))).containsExactly("Annuncio di A");
        call(a, get("/api/ads/" + altrui + "/score"), 404);
        call(b, get("/api/ads/" + suo + "/score"), 404);
        call(a, get("/api/ads/999999999/score"), 404);
    }

    @Test
    void senzaProfiloIlPunteggioSiBasaSoloSuCioCheSiSa() throws Exception {
        Login u = newUser();
        long vecchio = ad(u, "Vecchio", "Milano", "Testo", 29);
        long nuovo = ad(u, "Nuovo", "Milano", "Testo", 0);
        JsonNode page = ranked(u, "");
        assertThat(titles(page)).containsExactly("Nuovo", "Vecchio");
        JsonNode s = page.get("scores").get(String.valueOf(nuovo));
        assertThat(s.get("evaluated").asInt()).isEqualTo(1);       // solo la freschezza
        assertThat(s.get("active").asInt()).isEqualTo(7);
        JsonNode skills = s.get("components").get(0);
        assertThat(skills.get("value").isNull()).isTrue();
        assertThat(skills.get("points").isNull()).isTrue();
        assertThat(skills.get("evidence").asText()).contains("profilo");
        assertThat(page.get("scores").get(String.valueOf(vecchio)).get("score").asInt()).isLessThan(s.get("score").asInt());
    }

    @Test
    void laClassificaNonUsaLIA() throws Exception {
        Login u = newUser();
        profile(u, List.of("Java"), List.of("Dev"), List.of("Milano"), "REMOTE");
        ad(u, "Dev", "Milano", "Java", 1);
        ranked(u, "");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id = ?", Integer.class, u.id())).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_consents WHERE user_id = ?", Integer.class, u.id())).isZero();
    }

    @Test
    void cancellareIDatiDelCandidatoCancellaAncheLePreferenzeDellaClassifica() throws Exception {
        Login u = newUser();
        settings(u, Map.of("weights", Map.of("SKILLS", 2), "minSalaryYear", 30000), 200);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ranking_preferences WHERE user_id = ?", Integer.class, u.id())).isEqualTo(1);
        call(u, delete("/api/candidate"), 204);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ranking_preferences WHERE user_id = ?", Integer.class, u.id())).isZero();
        JsonNode s = body(call(u, get("/api/ranking/settings"), 200));
        assertThat(s.get("criteria").get(0).get("weight").asInt()).isEqualTo(5);   // tornano i valori predefiniti
    }

    @Test
    void ilOrdinamentoPerDataResta() throws Exception {
        Login u = newUser();
        ad(u, "Vecchio", "Milano", "x", 10);
        ad(u, "Nuovo", "Milano", "x", 1);
        JsonNode page = body(call(u, get("/api/ads?sort=date"), 200));
        assertThat(titles(page)).containsExactly("Nuovo", "Vecchio");
        assertThat(page.get("scores").isNull()).isTrue();
        assertThat(page.get("notRanked").asInt()).isZero();
    }
}
