package com.jobfinder.notification;

import com.jobfinder.mail.MailService;
import com.jobfinder.notification.NotificationDtos.DigestResult;
import com.jobfinder.notification.NotificationDtos.NotificationSettings;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;
import org.springframework.web.util.HtmlUtils;

import java.time.*;
import java.util.*;

/**
 * Email di riepilogo giornaliera: per ogni robot dell'utente, gli annunci trovati dall'ultimo riepilogo
 * che l'utente non ha ancora visto né scartato. Parte una volta al giorno, dopo l'ora scelta dall'utente
 * (fuso orario app.timezone); senza annunci nuovi non si invia nulla.
 */
@Service
public class DigestService {

    /** Annunci elencati per robot; per gli altri c'è il link al portale. */
    static final int ADS_PER_ROBOT = 10;

    private static final Logger log = LoggerFactory.getLogger(DigestService.class);

    private record DigestAd(long robotId, String robotName, long adId, String title, String company, String location,
                            String sourceName) {}

    private final JdbcTemplate jdbc;
    private final MailService mail;
    private final NotificationService notifications;
    private final String frontendUrl;
    private final ZoneId zone;

    public DigestService(JdbcTemplate jdbc, MailService mail, NotificationService notifications,
                         @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl,
                         @Value("${app.timezone:Europe/Rome}") String timezone) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.notifications = notifications;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
        this.zone = ZoneId.of(timezone);
    }

    @Scheduled(cron = "${app.digest.cron:0 */10 * * * *}")
    public void sendDue() {
        ZonedDateTime now = ZonedDateTime.now(zone);
        List<Map<String, Object>> users = jdbc.queryForList("""
                SELECT u.id, u.username, s.digest_hour, s.last_digest_at
                FROM users u LEFT JOIN user_notification_settings s ON s.user_id = u.id
                WHERE u.enabled AND COALESCE(s.email_digest, TRUE)
                """);
        for (Map<String, Object> u : users) {
            int hour = u.get("digest_hour") == null ? 8 : ((Number) u.get("digest_hour")).intValue();
            if (now.getHour() < hour) continue;
            java.sql.Timestamp last = (java.sql.Timestamp) u.get("last_digest_at");
            // last_digest_at è nell'ora locale del backend (variabile TZ): si confronta il giorno nel fuso del portale
            if (last != null && last.toLocalDateTime().atZone(ZoneId.systemDefault()).withZoneSameInstant(zone).toLocalDate()
                    .equals(now.toLocalDate())) continue;
            try {
                send(((Number) u.get("id")).longValue(), (String) u.get("username"));
            } catch (Exception e) {
                log.warn("Riepilogo per {} non inviato: {}", u.get("username"), e.getMessage());
            }
        }
    }

    /** "Inviami ora il riepilogo" dalla pagina Notifiche. */
    public DigestResult sendNow(String username) {
        return send(notifications.userId(username), username);
    }

    private DigestResult send(long userId, String username) {
        NotificationSettings prefs = notifications.settingsFor(userId);
        Map<String, Object> user = jdbc.queryForMap("SELECT email, first_name FROM users WHERE id = ?", userId);
        // dall'ultimo riepilogo; la prima volta, ultime 24 ore
        List<DigestAd> ads = jdbc.query("""
                SELECT r.id AS robot_id, r.name AS robot_name, a.id, a.title, a.company, a.location, s.name AS source_name
                FROM robot_job_ads l
                JOIN search_robots r ON r.id = l.robot_id
                JOIN job_ads a ON a.id = l.job_ad_id
                JOIN job_sources s ON s.code = a.source_code
                LEFT JOIN user_ad_states st ON st.user_id = r.user_id AND st.job_ad_id = a.id
                WHERE r.user_id = ? AND l.found_at > COALESCE(?, NOW() - INTERVAL '24 hours')
                  AND NOT COALESCE(st.dismissed, FALSE) AND st.seen_at IS NULL
                ORDER BY r.name, r.id, l.found_at DESC, a.id DESC
                """, (rs, i) -> new DigestAd(rs.getLong("robot_id"), rs.getString("robot_name"), rs.getLong("id"),
                rs.getString("title"), rs.getString("company"), rs.getString("location"), rs.getString("source_name")),
                userId, prefs.lastDigestAt() == null ? null : java.sql.Timestamp.valueOf(prefs.lastDigestAt()));

        // si annota l'invio anche se non c'è niente: il prossimo riepilogo riparte da qui
        jdbc.update("""
                INSERT INTO user_notification_settings (user_id, last_digest_at) VALUES (?, NOW())
                ON CONFLICT (user_id) DO UPDATE SET last_digest_at = NOW()
                """, userId);

        // un annuncio trovato da più robot si conta una volta sola
        int distinct = (int) ads.stream().map(DigestAd::adId).distinct().count();
        if (ads.isEmpty()) {
            return new DigestResult(false, 0, 0, mail.isSimulated(), "Nessun annuncio nuovo da segnalare: email non inviata.");
        }

        Map<Long, List<DigestAd>> byRobot = new LinkedHashMap<>();
        ads.forEach(a -> byRobot.computeIfAbsent(a.robotId(), k -> new ArrayList<>()).add(a));

        StringBuilder html = new StringBuilder();
        StringBuilder text = new StringBuilder();
        String firstName = (String) user.get("first_name");
        String hello = "Ciao" + (firstName != null ? " " + firstName : "") + ",";
        String intro = "i tuoi robot hanno trovato " + distinct + (distinct == 1 ? " annuncio nuovo" : " annunci nuovi")
                + " che non hai ancora visto.";
        html.append("<p>").append(esc(hello)).append(" ").append(esc(intro)).append("</p>");
        text.append(hello).append(' ').append(intro).append("\n\n");

        for (List<DigestAd> list : byRobot.values()) {
            DigestAd first = list.get(0);
            String robotLink = frontendUrl + "/?robotId=" + first.robotId() + "&state=new";
            html.append("<h2 style=\"font-size:16px;margin:24px 0 8px\">🤖 ").append(esc(first.robotName()))
                    .append(" <span style=\"color:#5d6779;font-weight:normal\">(").append(list.size()).append(")</span></h2>")
                    .append("<table role=\"presentation\" width=\"100%\" cellpadding=\"0\" cellspacing=\"0\">");
            text.append("== ").append(first.robotName()).append(" (").append(list.size()).append(") ==\n");
            for (DigestAd a : list.subList(0, Math.min(ADS_PER_ROBOT, list.size()))) {
                String link = frontendUrl + "/ads/" + a.adId();
                String meta = String.join(" · ", nonNull(a.company(), a.location(), a.sourceName()));
                html.append("<tr><td style=\"padding:8px 0;border-bottom:1px solid #eef0f4\">")
                        .append("<a href=\"").append(esc(link)).append("\" style=\"color:#2453d4;font-weight:bold;text-decoration:none\">")
                        .append(esc(a.title())).append("</a><br><span style=\"font-size:13px;color:#5d6779\">")
                        .append(esc(meta)).append("</span></td></tr>");
                text.append("- ").append(a.title()).append(meta.isEmpty() ? "" : " (" + meta + ")").append("\n  ").append(link).append('\n');
            }
            html.append("</table>");
            if (list.size() > ADS_PER_ROBOT) {
                int more = list.size() - ADS_PER_ROBOT;
                html.append("<p style=\"margin:8px 0 0;font-size:13px\"><a href=\"").append(esc(robotLink))
                        .append("\" style=\"color:#2453d4\">e altri ").append(more).append(" →</a></p>");
                text.append("  e altri ").append(more).append(": ").append(robotLink).append('\n');
            }
            text.append('\n');
        }
        html.append(EmailLayout.button(frontendUrl + "/?state=new", "Vedi tutti gli annunci nuovi"));

        String subject = "JobFinder: " + distinct + (distinct == 1 ? " annuncio nuovo" : " annunci nuovi");
        var result = mail.send((String) user.get("email"), subject,
                EmailLayout.wrap("Il tuo riepilogo di oggi", html.toString(), frontendUrl), text.toString());
        log.info("Riepilogo inviato a {}: {} annunci da {} robot", username, distinct, byRobot.size());
        return new DigestResult(true, distinct, byRobot.size(), result.simulated(),
                "Riepilogo inviato a " + user.get("email") + ": " + distinct + " annunci da " + byRobot.size() + " robot"
                        + (result.simulated() ? " (simulato: lo trovi in Mailpit, http://localhost:8025)." : "."));
    }

    private static List<String> nonNull(String... values) {
        return Arrays.stream(values).filter(v -> v != null && !v.isBlank()).toList();
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }
}
