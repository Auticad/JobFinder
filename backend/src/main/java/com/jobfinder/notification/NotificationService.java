package com.jobfinder.notification;

import com.jobfinder.common.ApiException;
import com.jobfinder.mail.MailService;
import com.jobfinder.notification.NotificationDtos.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.util.HtmlUtils;

import java.sql.Timestamp;
import java.util.List;
import java.util.Map;

/**
 * Notifiche dentro il sito (campanella) e avvisi sui robot.
 * Dopo ogni esecuzione: se ci sono annunci nuovi si crea una notifica; se il robot è fallito
 * {@value #FAILURE_STREAK} volte di fila si avvisa l'utente nel sito e, se lo desidera, per email
 * (una sola volta per serie di errori).
 */
@Service
public class NotificationService {

    static final int FAILURE_STREAK = 3;
    /** Giorni senza novità dopo i quali una candidatura aperta risulta «ferma», se l'utente non sceglie altro. */
    public static final int DEFAULT_STALLED_DAYS = 30;
    private static final int MAX_KEPT = 200;

    private static final Logger log = LoggerFactory.getLogger(NotificationService.class);

    private final JdbcTemplate jdbc;
    private final MailService mail;
    private final String frontendUrl;

    public NotificationService(JdbcTemplate jdbc, MailService mail, @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.jdbc = jdbc;
        this.mail = mail;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
    }

    // ---------------------------------------------------------------- dopo un'esecuzione

    /** Chiamato dal motore al termine di ogni esecuzione; gli errori qui non toccano l'esito del robot. */
    public void afterRun(long runId) {
        try {
            Map<String, Object> run = jdbc.queryForMap("""
                    SELECT rr.robot_id, rr.status, rr.ads_new, r.name, r.user_id, u.email, u.first_name
                    FROM robot_runs rr JOIN search_robots r ON r.id = rr.robot_id JOIN users u ON u.id = r.user_id
                    WHERE rr.id = ?
                    """, runId);
            long robotId = ((Number) run.get("robot_id")).longValue();
            long userId = ((Number) run.get("user_id")).longValue();
            String name = (String) run.get("name");
            int adsNew = ((Number) run.get("ads_new")).intValue();
            String status = (String) run.get("status");

            if (adsNew > 0) {
                create(userId, "NEW_ADS", name + ": " + adsNew + (adsNew == 1 ? " nuovo annuncio" : " nuovi annunci"),
                        null, "/?robotId=" + robotId + "&state=new", robotId);
            }
            if ("FAILED".equals(status) && failureStreak(robotId) == FAILURE_STREAK) {
                String lastMessage = jdbc.queryForObject("SELECT message FROM robot_runs WHERE id = ?", String.class, runId);
                String body = "Le ultime " + FAILURE_STREAK + " esecuzioni sono fallite"
                        + (lastMessage != null ? " (" + lastMessage + ")" : "")
                        + ". Controlla le fonti del robot o le Impostazioni.";
                create(userId, "ROBOT_FAILING", "Il robot \"" + name + "\" non funziona", body,
                        "/robots/" + robotId + "/activity", robotId);
                if (settingsFor(userId).emailFailures()) {
                    sendFailureEmail((String) run.get("email"), (String) run.get("first_name"), name, robotId, body);
                }
            }
        } catch (Exception e) {
            log.warn("Notifiche dell'esecuzione {} non create: {}", runId, e.getMessage());
        }
    }

    /** Esecuzioni FAILED consecutive più recenti (le saltate non interrompono la serie). */
    public int failureStreak(long robotId) {
        List<String> statuses = jdbc.queryForList("""
                SELECT status FROM robot_runs WHERE robot_id = ? AND status NOT IN ('RUNNING', 'SKIPPED')
                ORDER BY started_at DESC LIMIT 10
                """, String.class, robotId);
        int n = 0;
        for (String s : statuses) {
            if (!"FAILED".equals(s)) break;
            n++;
        }
        return n;
    }

    private void sendFailureEmail(String to, String firstName, String robotName, long robotId, String body) {
        String link = frontendUrl + "/robots/" + robotId + "/activity";
        String hello = "Ciao" + (firstName != null ? " " + firstName : "") + ",";
        String html = EmailLayout.wrap("Il robot \"" + robotName + "\" non funziona",
                "<p>" + HtmlUtils.htmlEscape(hello) + "</p><p>" + HtmlUtils.htmlEscape(body) + "</p>"
                        + EmailLayout.button(link, "Vedi l'attività del robot"),
                frontendUrl);
        String text = hello + "\n\n" + body + "\n\n" + link;
        try {
            mail.send(to, "JobFinder: il robot \"" + robotName + "\" non funziona", html, text);
        } catch (Exception e) {
            log.warn("Email di avviso per il robot {} non inviata: {}", robotId, e.getMessage());
        }
    }

    // ---------------------------------------------------------------- campanella

    @Transactional
    public void create(long userId, String type, String title, String body, String link, Long robotId) {
        jdbc.update("""
                INSERT INTO notifications (user_id, type, title, body, link, robot_id) VALUES (?, ?, ?, ?, ?, ?)
                """, userId, type, trim(title, 200), trim(body, 1000), link, robotId);
        // si tengono solo le più recenti
        jdbc.update("""
                DELETE FROM notifications WHERE user_id = ? AND id NOT IN
                  (SELECT id FROM notifications WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?)
                """, userId, userId, MAX_KEPT);
    }

    public NotificationList list(String username, int limit) {
        long userId = userId(username);
        List<NotificationItem> items = jdbc.query("""
                SELECT id, type, title, body, link, robot_id, created_at, read_at FROM notifications
                WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ?
                """, (rs, i) -> new NotificationItem(rs.getLong("id"), rs.getString("type"), rs.getString("title"),
                rs.getString("body"), rs.getString("link"), (Long) rs.getObject("robot_id", Long.class),
                rs.getTimestamp("created_at").toLocalDateTime(), rs.getTimestamp("read_at") != null),
                userId, Math.max(1, Math.min(limit, 100)));
        return new NotificationList(items, unread(userId));
    }

    public long unread(String username) {
        return unread(userId(username));
    }

    private long unread(long userId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE user_id = ? AND read_at IS NULL", Long.class, userId);
        return n == null ? 0 : n;
    }

    public void markRead(String username, long id) {
        int n = jdbc.update("UPDATE notifications SET read_at = COALESCE(read_at, NOW()) WHERE id = ? AND user_id = ?",
                id, userId(username));
        if (n == 0) throw ApiException.notFound("Notifica non trovata");
    }

    public int markAllRead(String username) {
        return jdbc.update("UPDATE notifications SET read_at = NOW() WHERE user_id = ? AND read_at IS NULL", userId(username));
    }

    // ---------------------------------------------------------------- preferenze

    public NotificationSettings settings(String username) {
        return settingsFor(userId(username));
    }

    public NotificationSettings settingsFor(long userId) {
        Map<String, Object> row = jdbc.queryForMap("""
                SELECT u.email, s.email_digest, s.digest_hour, s.email_failures, s.last_digest_at, s.stalled_days, s.email_reminders
                FROM users u LEFT JOIN user_notification_settings s ON s.user_id = u.id WHERE u.id = ?
                """, userId);
        Timestamp last = (Timestamp) row.get("last_digest_at");
        return new NotificationSettings(
                row.get("email_digest") == null || (Boolean) row.get("email_digest"),
                row.get("digest_hour") == null ? 8 : ((Number) row.get("digest_hour")).intValue(),
                row.get("email_failures") == null || (Boolean) row.get("email_failures"),
                last == null ? null : last.toLocalDateTime(),
                (String) row.get("email"),
                mail.isSimulated(),
                row.get("stalled_days") == null ? DEFAULT_STALLED_DAYS : ((Number) row.get("stalled_days")).intValue(),
                row.get("email_reminders") == null || (Boolean) row.get("email_reminders"));
    }

    public NotificationSettings updateSettings(String username, NotificationSettingsUpdate u) {
        long userId = userId(username);
        // i campi nuovi sono facoltativi: se il client non li manda si tiene il valore già salvato (o il predefinito)
        jdbc.update("""
                INSERT INTO user_notification_settings (user_id, email_digest, digest_hour, email_failures, stalled_days, email_reminders, updated_at)
                VALUES (?, ?, ?, ?, COALESCE(CAST(? AS SMALLINT), CAST(? AS SMALLINT)), COALESCE(CAST(? AS BOOLEAN), TRUE), NOW())
                ON CONFLICT (user_id) DO UPDATE SET email_digest = EXCLUDED.email_digest,
                    digest_hour = EXCLUDED.digest_hour, email_failures = EXCLUDED.email_failures,
                    stalled_days = CASE WHEN CAST(? AS SMALLINT) IS NULL THEN user_notification_settings.stalled_days ELSE EXCLUDED.stalled_days END,
                    email_reminders = CASE WHEN CAST(? AS BOOLEAN) IS NULL THEN user_notification_settings.email_reminders ELSE EXCLUDED.email_reminders END,
                    updated_at = NOW()
                """, userId, u.emailDigest(), u.digestHour(), u.emailFailures(),
                u.stalledDays(), DEFAULT_STALLED_DAYS, u.emailReminders(),
                u.stalledDays(), u.emailReminders());
        return settingsFor(userId);
    }

    long userId(String username) {
        try {
            Long id = jdbc.queryForObject("SELECT id FROM users WHERE username = ?", Long.class, username);
            if (id == null) throw ApiException.notFound("Utente non trovato");
            return id;
        } catch (EmptyResultDataAccessException e) {
            throw ApiException.notFound("Utente non trovato");
        }
    }

    private static String trim(String s, int max) {
        return s == null || s.length() <= max ? s : s.substring(0, max - 1) + "…";
    }
}
