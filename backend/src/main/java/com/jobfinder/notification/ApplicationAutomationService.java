package com.jobfinder.notification;

import com.jobfinder.mail.MailService;
import com.jobfinder.notification.NotificationDtos.NotificationSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Automazioni sulle candidature. Fanno solo due cose, sempre avvisando e mai decidendo al posto dell'utente:
 * <ul>
 *   <li>promemoria del colloquio, nelle 24 ore prima della data scelta dall'utente;</li>
 *   <li>avviso «senza novità» per le candidature aperte ferme da troppo tempo (soglia scelta dall'utente, 30 giorni
 *       se non ne sceglie una, 0 per spegnerlo).</li>
 * </ul>
 * Nessuna scheda viene spostata o cancellata: l'utente la trova nella bacheca con il segnale «senza novità» e
 * decide se è ancora in corso o se non ha avuto risposta.
 */
@Service
public class ApplicationAutomationService {

    /** Con quanto anticipo parte il promemoria del colloquio. */
    static final int REMINDER_HOURS = 24;
    /** Schede elencate nel corpo dell'avviso «senza novità»; per le altre c'è il link alla bacheca. */
    static final int STALLED_LISTED = 5;

    private static final Logger log = LoggerFactory.getLogger(ApplicationAutomationService.class);
    private static final DateTimeFormatter WHEN = DateTimeFormatter.ofPattern("EEEE d MMMM 'alle' HH:mm", Locale.ITALIAN);

    private final JdbcTemplate jdbc;
    private final NotificationService notifications;
    private final MailService mail;
    private final String frontendUrl;
    private final ZoneId zone;

    public ApplicationAutomationService(JdbcTemplate jdbc, NotificationService notifications, MailService mail,
                                        @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl,
                                        @Value("${app.timezone:Europe/Rome}") String timezone) {
        this.jdbc = jdbc;
        this.notifications = notifications;
        this.mail = mail;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.zone = ZoneId.of(timezone);
    }

    @Scheduled(cron = "${app.automation.cron:0 */30 * * * *}")
    public void run() {
        try {
            sendInterviewReminders(LocalDateTime.now(zone));
        } catch (Exception e) {
            log.warn("Promemoria dei colloqui non completati: {}", e.getMessage());
        }
        try {
            notifyStalled();
        } catch (Exception e) {
            log.warn("Avvisi sulle candidature ferme non completati: {}", e.getMessage());
        }
    }

    private record Interview(long userId, long adId, String title, String company, LocalDateTime at, String status) {}

    /**
     * Promemoria per i colloqui che iniziano nelle prossime {@value #REMINDER_HOURS} ore e per cui non è ancora partito.
     * La data del colloquio è nell'ora del portale ({@code app.timezone}), quindi si confronta con l'ora di quel fuso.
     */
    public int sendInterviewReminders(LocalDateTime now) {
        List<Interview> due = jdbc.query("""
                SELECT st.user_id, st.job_ad_id, a.title, a.company, st.interview_at, st.application_status
                FROM user_ad_states st JOIN job_ads a ON a.id = st.job_ad_id JOIN users u ON u.id = st.user_id
                WHERE u.enabled AND st.application_status IN ('INTERVIEW_HR', 'INTERVIEW_TECH')
                  AND st.interview_at IS NOT NULL AND st.interview_reminded_at IS NULL
                  AND st.interview_at >= ? AND st.interview_at <= ?
                ORDER BY st.interview_at
                """, (rs, i) -> new Interview(rs.getLong("user_id"), rs.getLong("job_ad_id"), rs.getString("title"),
                        rs.getString("company"), rs.getTimestamp("interview_at").toLocalDateTime(), rs.getString("application_status")),
                Timestamp.valueOf(now), Timestamp.valueOf(now.plusHours(REMINDER_HOURS)));
        int sent = 0;
        for (Interview iv : due) {
            try {
                remind(iv);
                // «avvisato» si segna per prima cosa dopo la notifica nel sito: un errore di email non la fa ripetere
                jdbc.update("UPDATE user_ad_states SET interview_reminded_at = NOW() WHERE user_id = ? AND job_ad_id = ?",
                        iv.userId(), iv.adId());
                sent++;
            } catch (Exception e) {
                log.warn("Promemoria del colloquio (annuncio {}) non creato: {}", iv.adId(), e.getMessage());
            }
        }
        return sent;
    }

    private void remind(Interview iv) {
        String kind = "INTERVIEW_TECH".equals(iv.status()) ? "Colloquio tecnico" : "Colloquio HR";
        String what = iv.title() + (iv.company() == null || iv.company().isBlank() ? "" : " · " + iv.company());
        String when = WHEN.format(iv.at());
        String title = kind + " " + when;
        notifications.create(iv.userId(), "INTERVIEW_REMINDER", title, what, "/ads/" + iv.adId(), null);
        NotificationSettings prefs = notifications.settingsFor(iv.userId());
        if (!prefs.emailReminders()) return;
        String link = frontendUrl + "/ads/" + iv.adId();
        String text = kind + ": " + what + "\n" + when + "\n\n" + link;
        String html = EmailLayout.wrap(title,
                "<p>" + HtmlUtils.htmlEscape(what) + "</p><p>" + HtmlUtils.htmlEscape(when) + "</p>"
                        + EmailLayout.button(link, "Apri l'annuncio"), frontendUrl);
        sendMail(prefs.email(), "JobFinder: " + title, html, text);
    }

    private record Stalled(long adId, String title, String company, int days) {}

    /**
     * Una notifica riassuntiva per utente, per le candidature aperte (Candidato, Colloquio HR, Colloquio tecnico) senza
     * novità da più della soglia scelta. Le schede con un colloquio ancora da fare non contano. L'avviso per una scheda
     * parte una volta sola: si riarma quando lo stato cambia o quando l'utente conferma «ancora in corso».
     */
    public int notifyStalled() {
        List<Map<String, Object>> users = jdbc.queryForList("""
                SELECT DISTINCT st.user_id
                FROM user_ad_states st JOIN users u ON u.id = st.user_id
                WHERE u.enabled AND st.application_status IN ('APPLIED', 'INTERVIEW_HR', 'INTERVIEW_TECH')
                  AND st.stalled_notified_at IS NULL
                """);
        int notified = 0;
        for (Map<String, Object> u : users) {
            long userId = ((Number) u.get("user_id")).longValue();
            try {
                if (notifyStalledFor(userId)) notified++;
            } catch (Exception e) {
                log.warn("Avviso sulle candidature ferme (utente {}) non creato: {}", userId, e.getMessage());
            }
        }
        return notified;
    }

    private boolean notifyStalledFor(long userId) {
        NotificationSettings prefs = notifications.settingsFor(userId);
        int days = prefs.stalledDays();
        if (days <= 0) return false;
        List<Stalled> stalled = jdbc.query("""
                SELECT st.job_ad_id, a.title, a.company,
                       CAST(EXTRACT(DAY FROM NOW() - GREATEST(COALESCE(st.status_changed_at, st.applied_at, st.updated_at),
                                                              COALESCE(st.review_at, 'epoch'::timestamp))) AS INT) AS days
                FROM user_ad_states st JOIN job_ads a ON a.id = st.job_ad_id
                WHERE st.user_id = ? AND st.application_status IN ('APPLIED', 'INTERVIEW_HR', 'INTERVIEW_TECH')
                  AND st.stalled_notified_at IS NULL
                  AND (st.interview_at IS NULL OR st.interview_at < ?)
                  AND GREATEST(COALESCE(st.status_changed_at, st.applied_at, st.updated_at),
                               COALESCE(st.review_at, 'epoch'::timestamp)) < NOW() - make_interval(days => ?)
                ORDER BY 4 DESC, st.job_ad_id
                """, (rs, i) -> new Stalled(rs.getLong("job_ad_id"), rs.getString("title"), rs.getString("company"), rs.getInt("days")),
                userId, Timestamp.valueOf(LocalDateTime.now(zone)), days);
        if (stalled.isEmpty()) return false;

        int n = stalled.size();
        List<String> rows = new ArrayList<>();
        for (Stalled s : stalled.subList(0, Math.min(n, STALLED_LISTED))) {
            rows.add(s.title() + (s.company() == null || s.company().isBlank() ? "" : " · " + s.company()) + " (" + s.days() + " giorni)");
        }
        if (n > STALLED_LISTED) rows.add("e altre " + (n - STALLED_LISTED));
        String title = n == 1 ? "1 candidatura senza novità da oltre " + days + " giorni"
                : n + " candidature senza novità da oltre " + days + " giorni";
        String body = String.join(" · ", rows) + ". Aprile in Candidature: segna «Ancora in corso» o «Nessuna risposta».";
        notifications.create(userId, "STALLED_APPLICATIONS", title, body, "/applications", null);

        // l'avviso non si ripete per le stesse schede; le schede restano dove sono
        for (Stalled s : stalled) {
            jdbc.update("UPDATE user_ad_states SET stalled_notified_at = NOW() WHERE user_id = ? AND job_ad_id = ?", userId, s.adId());
        }
        if (prefs.emailReminders()) {
            String link = frontendUrl + "/applications";
            StringBuilder html = new StringBuilder("<ul>");
            rows.forEach(r -> html.append("<li>").append(HtmlUtils.htmlEscape(r)).append("</li>"));
            html.append("</ul><p>Nessuna scheda è stata spostata: decidi tu se la candidatura è ancora in corso o se non ha avuto risposta.</p>");
            html.append(EmailLayout.button(link, "Apri le candidature"));
            String text = title + "\n\n- " + String.join("\n- ", rows) + "\n\n" + link;
            sendMail(prefs.email(), "JobFinder: " + title, EmailLayout.wrap(title, html.toString(), frontendUrl), text);
        }
        return true;
    }

    private void sendMail(String to, String subject, String html, String text) {
        try {
            mail.send(to, subject, html, text);
        } catch (Exception e) {
            log.warn("Email di promemoria non inviata: {}", e.getMessage());
        }
    }
}
