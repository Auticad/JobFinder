package com.jobfinder.notification;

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
import org.testcontainers.containers.PostgreSQLContainer;
import org.testcontainers.junit.jupiter.Container;
import org.testcontainers.junit.jupiter.Testcontainers;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

import java.time.LocalDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Automazioni delle candidature (Fase 10): data del colloquio, promemoria nelle 24 ore prima, avviso «senza novità»
 * (una volta sola, riarmato da un nuovo stato o da «Ancora in corso») e preferenze. Nessuna scheda cambia da sola.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Testcontainers
class ApplicationAutomationIntegrationTest {

    private static final String PASSWORD = "Prova2030xyz";

    @Container
    @ServiceConnection
    static PostgreSQLContainer<?> postgres = new PostgreSQLContainer<>("postgres:16-alpine");

    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder encoder;
    @Autowired ApplicationAutomationService automation;

    private record Login(String username, String bearer, long id) {}

    private Login newUser() throws Exception {
        String name = "aut" + UUID.randomUUID().toString().substring(0, 8);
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

    private JsonNode item(MvcResult r) throws Exception {
        return json.readTree(r.getResponse().getContentAsString());
    }

    /** Sposta indietro nel tempo l'ultima novità di una scheda. */
    private void age(Login l, long adId, int days) {
        jdbc.update("UPDATE user_ad_states SET status_changed_at = NOW() - make_interval(days => ?), applied_at = NOW() - make_interval(days => ?) "
                + "WHERE user_id = ? AND job_ad_id = ?", days, days, l.id(), adId);
    }

    private int notifications(Login l, String type) {
        return jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id = ? AND type = ?", Integer.class, l.id(), type);
    }

    private LocalDateTime tz(int hoursFromNow) {
        return LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")).plusHours(hoursFromNow).withSecond(0).withNano(0);
    }

    // ---------- data del colloquio ----------

    @Test
    void laDataDelColloquioSiImpostaSoloSuUnaSchedaInColloquioESiCancella() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev Java");
        // senza stato di colloquio non è ammessa
        setState(u, adId, Map.of("interviewAt", "2030-01-10T10:30"), 400);
        setState(u, adId, Map.of("applicationStatus", "APPLIED"), 200);
        setState(u, adId, Map.of("interviewAt", "2030-01-10T10:30"), 400);

        // stato e data insieme
        JsonNode it = item(setState(u, adId, Map.of("applicationStatus", "INTERVIEW_TECH", "interviewAt", "2030-01-10T10:30"), 200));
        assertThat(it.get("interviewAt").asText()).startsWith("2030-01-10T10:30");

        setState(u, adId, Map.of("interviewAt", "10/01/2030"), 400);
        // la data sopravvive a un'altra modifica e si cancella con ""
        JsonNode note = item(setState(u, adId, Map.of("note", "ok"), 200));
        assertThat(note.get("interviewAt").asText()).startsWith("2030-01-10T10:30");
        JsonNode cleared = item(setState(u, adId, Map.of("interviewAt", ""), 200));
        assertThat(cleared.get("interviewAt").isNull()).isTrue();
    }

    @Test
    void ilCambioDiDataRiarmaIlPromemoria() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev Java");
        setState(u, adId, Map.of("applicationStatus", "INTERVIEW_HR", "interviewAt", tz(5).toString()), 200);
        assertThat(automation.sendInterviewReminders(LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")))).isGreaterThanOrEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT interview_reminded_at IS NOT NULL FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Boolean.class, u.id(), adId)).isTrue();
        setState(u, adId, Map.of("interviewAt", tz(6).toString()), 200);
        assertThat(jdbc.queryForObject("SELECT interview_reminded_at IS NULL FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Boolean.class, u.id(), adId)).isTrue();
    }

    // ---------- promemoria del colloquio ----------

    @Test
    void ilPromemoriaPartePerUnColloquioNelleProssime24OreEUnaVoltaSola() throws Exception {
        Login u = newUser();
        long soon = savedAd(u, "Colloquio domani");
        long later = savedAd(u, "Colloquio tra una settimana");
        long past = savedAd(u, "Colloquio già avvenuto");
        setState(u, soon, Map.of("applicationStatus", "INTERVIEW_HR", "interviewAt", tz(10).toString()), 200);
        setState(u, later, Map.of("applicationStatus", "INTERVIEW_TECH", "interviewAt", tz(24 * 7).toString()), 200);
        setState(u, past, Map.of("applicationStatus", "INTERVIEW_HR", "interviewAt", tz(-3).toString()), 200);

        automation.sendInterviewReminders(LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")));
        assertThat(notifications(u, "INTERVIEW_REMINDER")).isEqualTo(1);
        String title = jdbc.queryForObject("SELECT title FROM notifications WHERE user_id = ? AND type = 'INTERVIEW_REMINDER'", String.class, u.id());
        assertThat(title).startsWith("Colloquio HR");
        String link = jdbc.queryForObject("SELECT link FROM notifications WHERE user_id = ? AND type = 'INTERVIEW_REMINDER'", String.class, u.id());
        assertThat(link).isEqualTo("/ads/" + soon);

        // seconda esecuzione: nessun doppione
        automation.sendInterviewReminders(LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")));
        assertThat(notifications(u, "INTERVIEW_REMINDER")).isEqualTo(1);

        // quando si avvicina anche l'altro, parte il suo
        automation.sendInterviewReminders(LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")).plusDays(6).plusHours(12));
        assertThat(notifications(u, "INTERVIEW_REMINDER")).isEqualTo(2);
    }

    @Test
    void unColloquioNonPiuInColloquioNonGeneraPromemoria() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev");
        setState(u, adId, Map.of("applicationStatus", "INTERVIEW_HR", "interviewAt", tz(3).toString()), 200);
        setState(u, adId, Map.of("applicationStatus", "REJECTED"), 200);
        automation.sendInterviewReminders(LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")));
        assertThat(notifications(u, "INTERVIEW_REMINDER")).isZero();
    }

    // ---------- candidature ferme ----------

    @Test
    void unaCandidaturaFermaOltreLaSogliaDaUnSoloAvvisoENessunaSchedaSiSposta() throws Exception {
        Login u = newUser();
        long old = savedAd(u, "Candidatura vecchia");
        long fresh = savedAd(u, "Candidatura recente");
        long offer = savedAd(u, "Offerta vecchia");
        setState(u, old, Map.of("applicationStatus", "APPLIED"), 200);
        setState(u, fresh, Map.of("applicationStatus", "APPLIED"), 200);
        setState(u, offer, Map.of("applicationStatus", "OFFER"), 200);
        age(u, old, 45);
        age(u, offer, 90);   // l'offerta non è «ferma»: è una decisione dell'utente

        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);
        String body = jdbc.queryForObject("SELECT body FROM notifications WHERE user_id = ? AND type = 'STALLED_APPLICATIONS'", String.class, u.id());
        assertThat(body).contains("Candidatura vecchia").doesNotContain("recente").doesNotContain("Offerta");
        assertThat(jdbc.queryForObject("SELECT link FROM notifications WHERE user_id = ? AND type = 'STALLED_APPLICATIONS'", String.class, u.id()))
                .isEqualTo("/applications");

        // le schede non sono state toccate
        assertThat(jdbc.queryForObject("SELECT application_status FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?", String.class, u.id(), old))
                .isEqualTo("APPLIED");
        assertThat(jdbc.queryForObject("SELECT saved FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?", Boolean.class, u.id(), old)).isTrue();

        // una seconda esecuzione non ripete l'avviso
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);
    }

    @Test
    void ancoraInCorsoAzzeraIlConteggioEDopoAltriGiorniArrivaUnNuovoAvviso() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev");
        setState(u, adId, Map.of("applicationStatus", "INTERVIEW_HR"), 200);
        age(u, adId, 40);
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);

        JsonNode it = item(setState(u, adId, Map.of("stillActive", true), 200));
        assertThat(it.get("reviewAt").isNull()).isFalse();
        assertThat(it.get("applicationStatus").asText()).isEqualTo("INTERVIEW_HR");
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);   // appena rivista: non è ferma

        // passano altri 40 giorni dalla conferma
        jdbc.update("UPDATE user_ad_states SET review_at = NOW() - INTERVAL '40 days' WHERE user_id = ? AND job_ad_id = ?", u.id(), adId);
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(2);
    }

    @Test
    void unNuovoStatoRiarmaLAvvisoEUnColloquioFuturoNonEFermo() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev");
        setState(u, adId, Map.of("applicationStatus", "APPLIED"), 200);
        age(u, adId, 40);
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT stalled_notified_at IS NOT NULL FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Boolean.class, u.id(), adId)).isTrue();

        // cambio di stato: l'avviso si riarma
        setState(u, adId, Map.of("applicationStatus", "INTERVIEW_HR", "interviewAt", tz(24 * 3).toString()), 200);
        assertThat(jdbc.queryForObject("SELECT stalled_notified_at IS NULL FROM user_ad_states WHERE user_id = ? AND job_ad_id = ?",
                Boolean.class, u.id(), adId)).isTrue();
        // anche se il conteggio fosse vecchio, con un colloquio ancora da fare la scheda non è ferma
        age(u, adId, 60);
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);
    }

    @Test
    void laSogliaSiScegliENullaSpegneLAvviso() throws Exception {
        Login u = newUser();
        long adId = savedAd(u, "Dev");
        setState(u, adId, Map.of("applicationStatus", "APPLIED"), 200);
        age(u, adId, 20);

        // soglia predefinita 30: a 20 giorni non è ferma
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isZero();

        // soglia 14: lo è
        mvc.perform(put("/api/notifications/settings").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"emailDigest\":true,\"digestHour\":8,\"emailFailures\":true,\"stalledDays\":14,\"emailReminders\":false}"))
                .andExpect(status().isOk());
        automation.notifyStalled();
        assertThat(notifications(u, "STALLED_APPLICATIONS")).isEqualTo(1);

        // con 0 l'avviso è spento per le schede nuove
        Login v = newUser();
        long adV = savedAd(v, "Dev");
        setState(v, adV, Map.of("applicationStatus", "APPLIED"), 200);
        age(v, adV, 100);
        mvc.perform(put("/api/notifications/settings").header("Authorization", auth(v)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"emailDigest\":true,\"digestHour\":8,\"emailFailures\":true,\"stalledDays\":0}"))
                .andExpect(status().isOk());
        automation.notifyStalled();
        assertThat(notifications(v, "STALLED_APPLICATIONS")).isZero();
    }

    // ---------- preferenze ----------

    @Test
    void leNuovePreferenzeHannoUnPredefinitoEIVecchiClientNonLeCambiano() throws Exception {
        Login u = newUser();
        JsonNode s = json.readTree(mvc.perform(get("/api/notifications/settings").header("Authorization", auth(u)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(s.get("stalledDays").asInt()).isEqualTo(30);
        assertThat(s.get("emailReminders").asBoolean()).isTrue();

        mvc.perform(put("/api/notifications/settings").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"emailDigest\":true,\"digestHour\":8,\"emailFailures\":true,\"stalledDays\":45,\"emailReminders\":false}"))
                .andExpect(status().isOk());
        // un client che non conosce i campi nuovi li lascia come sono
        JsonNode after = json.readTree(mvc.perform(put("/api/notifications/settings").header("Authorization", auth(u))
                        .contentType(MediaType.APPLICATION_JSON).content("{\"emailDigest\":false,\"digestHour\":9,\"emailFailures\":true}"))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString());
        assertThat(after.get("emailDigest").asBoolean()).isFalse();
        assertThat(after.get("stalledDays").asInt()).isEqualTo(45);
        assertThat(after.get("emailReminders").asBoolean()).isFalse();

        mvc.perform(put("/api/notifications/settings").header("Authorization", auth(u)).contentType(MediaType.APPLICATION_JSON)
                .content("{\"emailDigest\":true,\"digestHour\":8,\"emailFailures\":true,\"stalledDays\":400}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void gliAltriUtentiNonVedonoNeAvvisiNeDate() throws Exception {
        Login a = newUser();
        Login b = newUser();
        long adId = savedAd(a, "Dev di A");
        setState(a, adId, Map.of("applicationStatus", "INTERVIEW_HR", "interviewAt", tz(2).toString()), 200);
        setState(b, adId, Map.of("interviewAt", tz(2).toString()), 404);
        automation.sendInterviewReminders(LocalDateTime.now(java.time.ZoneId.of("Europe/Rome")));
        assertThat(notifications(a, "INTERVIEW_REMINDER")).isEqualTo(1);
        assertThat(notifications(b, "INTERVIEW_REMINDER")).isZero();
    }
}
