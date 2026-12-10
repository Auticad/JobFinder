package com.jobfinder.ranking;

import com.jobfinder.ai.EmbeddingClient;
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
 * Affinità semantica (Fase 7) su un PostgreSQL vero con un servizio di embeddings finto "esterno" che registra i testi
 * ricevuti: consenso, testo inviato (solo i campi del profilo ammessi), memoria dei vettori, tetto per calcolo,
 * classifica e spiegazione, nessuna chiamata durante la lettura, revoca e cancellazione, isolamento, registro d'uso, verifica.
 */
@SpringBootTest(properties = {"app.ai.provider=none", "app.ai.monthly-budget-usd=0", "app.ai.daily-limit-per-user=2",
        "app.semantic.max-per-refresh=5", "app.semantic.min-reference=3", "app.ranking.max-ads=50"})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
@Import(SemanticIntegrationTest.FakeConfig.class)
class SemanticIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";
    private static final int DIMS = 64;

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    /** Servizio di embeddings finto: vettori "a sacco di parole" deterministici (parole uguali = vettori vicini). */
    static class FakeEmbeddings implements EmbeddingClient {
        final List<List<String>> calls = new ArrayList<>();
        volatile boolean available = true;

        @Override public boolean available() { return available; }
        @Override public String unavailableReason() { return "Servizio di prova spento"; }
        @Override public String model() { return "fake-embed"; }
        @Override public long costMicroUsd(int tokens) { return tokens; }
        @Override public synchronized Result embed(List<String> inputs) {
            calls.add(List.copyOf(inputs));
            List<float[]> out = new ArrayList<>();
            int tokens = 0;
            for (String t : inputs) {
                float[] v = new float[DIMS];
                for (String w : t.toLowerCase(Locale.ROOT).split("[^\\p{L}\\p{N}]+")) {
                    if (w.isBlank()) continue;
                    v[Math.floorMod(w.hashCode(), DIMS)] += 1;
                    tokens++;
                }
                out.add(v);
            }
            return new Result(out, tokens, "fake-embed");
        }
        synchronized int ads() { return calls.stream().mapToInt(List::size).sum(); }
    }

    @TestConfiguration
    static class FakeConfig {
        @Bean @Primary FakeEmbeddings fakeEmbeddings() { return new FakeEmbeddings(); }
    }

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired FakeEmbeddings fake;

    @BeforeEach
    void reset() {
        fake.calls.clear();
        fake.available = true;
    }

    // ---------- utilità ----------

    private record Login(String username, String bearer, long id) {}

    private Login newUser() throws Exception {
        String name = "sem" + UUID.randomUUID().toString().substring(0, 8);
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

    private void profile(Login l) throws Exception {
        Map<String, Object> p = Map.of("headline", "Sviluppatore backend", "summary", "Servizi Spring e database relazionali",
                "experience", "Per Contoso Spa ho scritto servizi nel 2019", "skills", List.of("Java | Jvm", "Spring"), "languages", List.of(),
                "desiredRoles", List.of("Backend Developer"), "desiredLocations", List.of("Milano"), "remotePreference", "ANY");
        call(l, put("/api/candidate/profile").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(p)), 200);
    }

    private void consent(Login l, boolean granted) throws Exception {
        call(l, put("/api/ranking/semantic/consent").contentType(MediaType.APPLICATION_JSON)
                .content("{\"granted\":" + granted + "}"), 200);
    }

    private JsonNode semStatus(Login l) throws Exception {
        return body(call(l, get("/api/ranking/semantic/status"), 200));
    }

    private JsonNode refresh(Login l) throws Exception {
        return body(call(l, post("/api/ranking/semantic/refresh"), 200));
    }

    /** Ripete il calcolo finché non resta nulla da fare (ogni giro ha un tetto). */
    private void refreshAll(Login l) throws Exception {
        for (int i = 0; i < 10; i++) {
            if (refresh(l).get("remaining").asInt() == 0) return;
        }
        throw new AssertionError("Il calcolo non finisce");
    }

    private long ad(Login owner, String title, String text) {
        long id = jdbc.queryForObject("""
                INSERT INTO job_ads (source_code, external_id, url, title, company, location, description_excerpt,
                                     description_full, remote, published_at)
                VALUES ((SELECT code FROM job_sources ORDER BY code LIMIT 1), gen_random_uuid()::text,
                        'http://example.com/' || gen_random_uuid(), ?, 'Acme', 'Milano', ?, ?, FALSE, NOW())
                RETURNING id
                """, Long.class, title, text, text);
        Long robot = jdbc.query("SELECT id FROM search_robots WHERE user_id = ? LIMIT 1", rs -> rs.next() ? rs.getLong(1) : null, owner.id());
        if (robot == null) {
            robot = jdbc.queryForObject("INSERT INTO search_robots (user_id, name, keywords) VALUES (?, 'Robot di prova', 'x') RETURNING id",
                    Long.class, owner.id());
        }
        jdbc.update("INSERT INTO robot_job_ads (robot_id, job_ad_id) VALUES (?, ?)", robot, id);
        return id;
    }

    private static final String TECH = "sviluppatore backend java spring servizi database relazionali";
    private static final String FOOD = "cuoco ristorante cucina pasticceria pranzo cena";

    private void ads(Login u, int tech, int food) {
        for (int i = 0; i < tech; i++) ad(u, "Sviluppatore " + i, TECH + " progetto" + i);
        for (int i = 0; i < food; i++) ad(u, "Cuoco " + i, FOOD + " locale" + i);
    }

    private void onlySemantic(Login u, int weight) throws Exception {
        Map<String, Object> w = new java.util.LinkedHashMap<>();
        for (String c : List.of("SKILLS", "ROLE", "LOCATION", "REMOTE", "CONTRACT", "SALARY", "FRESHNESS")) w.put(c, 0);
        w.put("SEMANTIC", weight);
        call(u, put("/api/ranking/settings").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("weights", w))), 200);
    }

    private JsonNode ranked(Login l) throws Exception {
        return body(call(l, get("/api/ads?sort=score&size=50"), 200));
    }

    private static List<String> titles(JsonNode page) {
        List<String> out = new ArrayList<>();
        page.get("items").forEach(a -> out.add(a.get("title").asText()));
        return out;
    }

    private int vectorsOfProfile(Login l) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM profile_embeddings WHERE user_id = ?", Integer.class, l.id());
    }

    // ---------- consenso e disponibilità ----------

    @Test
    void senzaConsensoNienteSiInviaESenzaAccessoSiRifiuta() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 2, 0);
        mvc.perform(get("/api/ranking/semantic/status")).andExpect(status().isUnauthorized());
        JsonNode s = semStatus(u);
        assertThat(s.get("consentGranted").asBoolean()).isFalse();
        assertThat(s.get("available").asBoolean()).isTrue();
        assertThat(s.get("model").asText()).isEqualTo("fake-embed");
        JsonNode r = body(call(u, post("/api/ranking/semantic/refresh"), 403));
        assertThat(r.get("message").asText()).contains("acconsentire");
        assertThat(fake.calls).isEmpty();
    }

    @Test
    void ilConsensoDegliEmbeddingsEIndipendenteDaQuelloDellIaDiTesto() throws Exception {
        Login u = newUser();
        consent(u, true);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_consents WHERE user_id = ? AND purpose = 'EMBEDDINGS_OPENAI' AND revoked_at IS NULL",
                Integer.class, u.id())).isEqualTo(1);
        JsonNode ai = body(call(u, get("/api/ai/status"), 200));
        assertThat(ai.get("consentGranted").asBoolean()).isFalse();
    }

    @Test
    void seIlServizioNonEConfiguratoIlCalcoloDaErrore503() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 1, 0);
        consent(u, true);
        fake.available = false;
        assertThat(semStatus(u).get("available").asBoolean()).isFalse();
        JsonNode r = body(call(u, post("/api/ranking/semantic/refresh"), 503));
        assertThat(r.get("message").asText()).contains("spento");
    }

    @Test
    void senzaProfiloIlCalcoloSiRifiuta() throws Exception {
        Login u = newUser();
        ads(u, 1, 0);
        consent(u, true);
        JsonNode r = body(call(u, post("/api/ranking/semantic/refresh"), 400));
        assertThat(r.get("message").asText()).contains("profilo");
        assertThat(fake.calls).isEmpty();
    }

    // ---------- che cosa parte verso il servizio ----------

    @Test
    void ilProfiloInviatoHaSoloTitoloRuoliCompetenzeERiepilogo() throws Exception {
        Login u = newUser();
        profile(u);
        ad(u, "Sviluppatore", TECH);
        consent(u, true);
        refresh(u);

        List<String> sent = new ArrayList<>();
        fake.calls.forEach(sent::addAll);
        String profileText = sent.stream().filter(t -> t.contains("Titolo professionale")).findFirst().orElseThrow();
        assertThat(profileText).contains("Sviluppatore backend").contains("Backend Developer").contains("Java").contains("Spring")
                .contains("Servizi Spring e database relazionali");
        // né alias, né esperienze, né dati personali, né zone
        assertThat(String.join("\n", sent)).doesNotContain("Jvm").doesNotContain("Contoso").doesNotContain("Giuseppe")
                .doesNotContain("Verdi").doesNotContain("example.com").doesNotContain("Milano");
    }

    @Test
    void dellAnnuncioParteIlTestoSenzaAziendaELocalita() throws Exception {
        Login u = newUser();
        profile(u);
        ad(u, "Titolo dell'annuncio", TECH);
        consent(u, true);
        refresh(u);
        List<String> sent = new ArrayList<>();
        fake.calls.forEach(sent::addAll);
        String adText = sent.stream().filter(t -> t.startsWith("Titolo dell'annuncio")).findFirst().orElseThrow();
        assertThat(adText).contains(TECH).doesNotContain("Acme").doesNotContain("Milano");
    }

    // ---------- memoria dei vettori e tetto ----------

    @Test
    void iVettoriSiCalcolanoUnaVoltaESiRicalcolanoSoloSeIlTestoCambia() throws Exception {
        Login u = newUser();
        profile(u);
        long a = ad(u, "Uno", TECH);
        ad(u, "Due", TECH + " altro");
        consent(u, true);

        JsonNode first = refresh(u);
        assertThat(first.get("embeddedAds").asInt()).isEqualTo(2);
        assertThat(first.get("profileEmbedded").asBoolean()).isTrue();
        assertThat(first.get("remaining").asInt()).isZero();
        assertThat(first.get("tokens").asInt()).isGreaterThan(0);
        assertThat(fake.ads()).isEqualTo(3);                       // profilo + 2 annunci

        fake.calls.clear();
        JsonNode second = refresh(u);
        assertThat(second.get("embeddedAds").asInt()).isZero();
        assertThat(second.get("profileEmbedded").asBoolean()).isFalse();
        assertThat(fake.calls).isEmpty();                          // nessuna chiamata: tutto già calcolato

        jdbc.update("UPDATE job_ads SET description_full = ? WHERE id = ?", "Testo completamente nuovo per cuoco", a);
        JsonNode third = refresh(u);
        assertThat(third.get("embeddedAds").asInt()).isEqualTo(1);
        assertThat(fake.ads()).isEqualTo(1);

        fake.calls.clear();
        profileChanged(u);
        JsonNode fourth = refresh(u);
        assertThat(fourth.get("profileEmbedded").asBoolean()).isTrue();
        assertThat(fourth.get("embeddedAds").asInt()).isZero();
    }

    private void profileChanged(Login u) throws Exception {
        Map<String, Object> p = Map.of("headline", "Data engineer", "summary", "", "experience", "", "skills", List.of("Python"),
                "languages", List.of(), "desiredRoles", List.of("Data Engineer"), "desiredLocations", List.of(), "remotePreference", "ANY");
        call(u, put("/api/candidate/profile").contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(p)), 200);
    }

    @Test
    void ilTettoPerCalcoLimitaLaSpesaEIlResiduoSiDichiara() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 12, 0);
        consent(u, true);

        JsonNode s = semStatus(u);
        assertThat(s.get("adsTotal").asInt()).isEqualTo(12);
        assertThat(s.get("adsPending").asInt()).isEqualTo(12);
        assertThat(s.get("maxPerRefresh").asInt()).isEqualTo(5);

        JsonNode r1 = refresh(u);
        assertThat(r1.get("embeddedAds").asInt()).isEqualTo(5);
        assertThat(r1.get("remaining").asInt()).isEqualTo(7);
        assertThat(semStatus(u).get("adsReady").asInt()).isEqualTo(5);
        JsonNode r2 = refresh(u);
        assertThat(r2.get("remaining").asInt()).isEqualTo(2);
        JsonNode r3 = refresh(u);
        assertThat(r3.get("remaining").asInt()).isZero();
        assertThat(semStatus(u).get("adsReady").asInt()).isEqualTo(12);
        assertThat(semStatus(u).get("profileReady").asBoolean()).isTrue();
    }

    // ---------- classifica ----------

    @Test
    void conIlPesoAttivoGliAnnunciPiuVicinoAlProfiloVengonoPrimaConLaSpiegazione() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 4, 4);
        consent(u, true);
        refreshAll(u);
        onlySemantic(u, 5);

        JsonNode page = ranked(u);
        List<String> t = titles(page);
        assertThat(t).hasSize(8);
        assertThat(t.subList(0, 4)).allMatch(x -> x.startsWith("Sviluppatore"));
        assertThat(t.subList(4, 8)).allMatch(x -> x.startsWith("Cuoco"));

        JsonNode top = page.get("items").get(0);
        JsonNode score = page.get("scores").get(top.get("id").asText());
        assertThat(score.get("components")).hasSize(1);
        JsonNode c = score.get("components").get(0);
        assertThat(c.get("criterion").asText()).isEqualTo("SEMANTIC");
        assertThat(c.get("evidence").asText()).contains("dei tuoi 8 annunci").contains("relativo");
        assertThat(score.get("score").asInt()).isGreaterThan(page.get("scores").get(page.get("items").get(7).get("id").asText()).get("score").asInt());

        // il dettaglio coincide con la lista
        JsonNode detail = body(call(u, get("/api/ads/" + top.get("id").asLong() + "/score"), 200));
        assertThat(detail.get("score").asInt()).isEqualTo(score.get("score").asInt());
        assertThat(detail.get("components").get(0).get("evidence").asText()).isEqualTo(c.get("evidence").asText());
    }

    @Test
    void laLetturaDellaClassificaNonChiamaMaiIlServizio() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 3, 3);
        consent(u, true);
        refreshAll(u);
        onlySemantic(u, 5);
        fake.calls.clear();
        ranked(u);
        ranked(u);
        call(u, get("/api/ranking/settings"), 200);
        call(u, get("/api/ranking/semantic/status"), 200);
        call(u, get("/api/ranking/semantic/check"), 200);
        assertThat(fake.calls).isEmpty();
    }

    @Test
    void conPesoZeroIlCriterioNonCompare() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 3, 3);
        consent(u, true);
        refreshAll(u);
        JsonNode page = ranked(u);
        page.get("scores").forEach(sc -> sc.get("components").forEach(c -> assertThat(c.get("criterion").asText()).isNotEqualTo("SEMANTIC")));
        JsonNode settings = body(call(u, get("/api/ranking/settings"), 200));
        JsonNode sem = null;
        for (JsonNode c : settings.get("criteria")) if (c.get("id").asText().equals("SEMANTIC")) sem = c;
        assertThat(sem).isNotNull();
        assertThat(sem.get("weight").asInt()).isZero();
        assertThat(sem.get("ready").asBoolean()).isTrue();         // consenso e vettore del profilo ci sono
    }

    @Test
    void senzaVettoriIlCriterioEFuoriDalCalcoloConIlMotivo() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 3, 0);
        onlySemantic(u, 3);
        JsonNode page = ranked(u);
        JsonNode first = page.get("scores").get(page.get("items").get(0).get("id").asText());
        assertThat(first.get("score").isNull()).isTrue();
        assertThat(first.get("evaluated").asInt()).isZero();
        assertThat(first.get("components").get(0).get("evidence").asText()).contains("consenso");
        JsonNode settings = body(call(u, get("/api/ranking/settings"), 200));
        for (JsonNode c : settings.get("criteria")) {
            if (c.get("id").asText().equals("SEMANTIC")) assertThat(c.get("ready").asBoolean()).isFalse();
        }
    }

    @Test
    void conPochiAnnunciDiRiferimentoIlCriterioNonSiInventa() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 2, 0);                                              // sotto il minimo di 3
        consent(u, true);
        refreshAll(u);
        onlySemantic(u, 3);
        JsonNode page = ranked(u);
        JsonNode sc = page.get("scores").get(page.get("items").get(0).get("id").asText());
        assertThat(sc.get("score").isNull()).isTrue();
        assertThat(sc.get("components").get(0).get("evidence").asText()).contains("almeno 3");
    }

    // ---------- revoca, cancellazione, isolamento ----------

    @Test
    void laRevocaDelConsensoCancellaIlVettoreDelProfilo() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 2, 0);
        consent(u, true);
        refresh(u);
        assertThat(vectorsOfProfile(u)).isEqualTo(1);
        consent(u, false);
        assertThat(vectorsOfProfile(u)).isZero();
        assertThat(semStatus(u).get("consentGranted").asBoolean()).isFalse();
        call(u, post("/api/ranking/semantic/refresh"), 403);
    }

    @Test
    void laCancellazioneDeiDatiDelCandidatoCancellaIlVettoreDelProfilo() throws Exception {
        Login u = newUser();
        profile(u);
        ad(u, "Uno", TECH);
        consent(u, true);
        refresh(u);
        assertThat(vectorsOfProfile(u)).isEqualTo(1);
        call(u, delete("/api/candidate"), 204);
        assertThat(vectorsOfProfile(u)).isZero();
    }

    @Test
    void ognunoVedeSoloIPropriDatiEIlVettoreDiUnAltroNonServe() throws Exception {
        Login a = newUser();
        Login b = newUser();
        profile(a);
        profile(b);
        ads(a, 3, 0);
        consent(a, true);
        refreshAll(a);
        assertThat(semStatus(b).get("adsTotal").asInt()).isZero();
        assertThat(semStatus(b).get("profileReady").asBoolean()).isFalse();
        assertThat(vectorsOfProfile(a)).isEqualTo(1);
        assertThat(vectorsOfProfile(b)).isZero();
        // b non ha consenso: non può calcolare e non eredita il vettore del profilo di a
        call(b, post("/api/ranking/semantic/refresh"), 403);
        onlySemantic(b, 3);
        assertThat(titles(ranked(b))).isEmpty();
    }

    // ---------- registro d'uso ----------

    @Test
    void ilCostoSiRegistraComeEmbeddingsENonConsumaLaQuotaGiornalieraDelTesto() throws Exception {
        Login u = newUser();
        profile(u);
        ads(u, 3, 0);
        consent(u, true);
        refreshAll(u);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id = ? AND purpose = 'EMBEDDINGS'", Integer.class, u.id()))
                .isGreaterThanOrEqualTo(2);                         // una chiamata per il profilo, una per gli annunci
        assertThat(jdbc.queryForObject("SELECT COALESCE(SUM(cost_micro_usd), 0) FROM ai_usage WHERE user_id = ? AND purpose = 'EMBEDDINGS'",
                Long.class, u.id())).isGreaterThan(0);
        JsonNode ai = body(call(u, get("/api/ai/status"), 200));
        assertThat(ai.get("dailyUsed").asInt()).isZero();          // il limite giornaliero di prova è 2: le chiamate non lo toccano
        assertThat(ai.get("monthCostUsd").asDouble()).isGreaterThan(0);
    }

    // ---------- verifica sui propri dati ----------

    private void state(Login u, long adId, boolean saved, boolean dismissed) {
        jdbc.update("INSERT INTO user_ad_states (user_id, job_ad_id, saved, dismissed) VALUES (?, ?, ?, ?)", u.id(), adId, saved, dismissed);
    }

    @Test
    void laVerificaMisuraLaSeparazioneTraSalvatiEScartatiSoloSeCiSonoDatiAbbastanza() throws Exception {
        Login u = newUser();
        profile(u);
        consent(u, true);
        List<Long> good = new ArrayList<>();
        List<Long> bad = new ArrayList<>();
        for (int i = 0; i < 9; i++) good.add(ad(u, "Sviluppatore " + i, TECH + " progetto" + i));
        for (int i = 0; i < 9; i++) bad.add(ad(u, "Cuoco " + i, FOOD + " locale" + i));
        good.forEach(id -> state(u, id, true, false));
        bad.forEach(id -> state(u, id, false, true));
        refreshAll(u);

        JsonNode check = body(call(u, get("/api/ranking/semantic/check"), 200));
        assertThat(check.get("positives").asInt()).isEqualTo(9);
        assertThat(check.get("negatives").asInt()).isEqualTo(9);
        assertThat(check.get("enough").asBoolean()).isTrue();
        JsonNode cos = check.get("measures").get(0);
        assertThat(cos.get("id").asText()).isEqualTo("COSINE");
        assertThat(cos.get("auc").asDouble()).isEqualTo(1.0);       // temi completamente diversi: separazione perfetta
        assertThat(check.get("measures")).hasSize(3);
        assertThat(check.get("notes").toString()).contains("ragioni diverse");
    }

    @Test
    void conPochiCasiLaVerificaDiceCheNonEAffidabile() throws Exception {
        Login u = newUser();
        profile(u);
        consent(u, true);
        long a = ad(u, "Sviluppatore", TECH);
        long b = ad(u, "Cuoco", FOOD);
        state(u, a, true, false);
        state(u, b, false, true);
        refreshAll(u);
        JsonNode check = body(call(u, get("/api/ranking/semantic/check"), 200));
        assertThat(check.get("positives").asInt()).isEqualTo(1);
        assertThat(check.get("negatives").asInt()).isEqualTo(1);
        assertThat(check.get("enough").asBoolean()).isFalse();
        assertThat(check.get("notes").toString()).contains("almeno 8");
    }

    @Test
    void laVerificaSenzaVettoreDelProfiloLoDice() throws Exception {
        Login u = newUser();
        JsonNode check = body(call(u, get("/api/ranking/semantic/check"), 200));
        assertThat(check.get("enough").asBoolean()).isFalse();
        assertThat(check.get("measures")).isEmpty();
        assertThat(check.get("notes").toString()).contains("Calcola");
    }
}
