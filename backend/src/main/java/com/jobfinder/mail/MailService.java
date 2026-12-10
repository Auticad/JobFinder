package com.jobfinder.mail;

import com.jobfinder.settings.SettingsService;
import jakarta.mail.internet.InternetAddress;
import jakarta.mail.internet.MimeMessage;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.mail.javamail.JavaMailSenderImpl;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;

import java.util.Properties;

/**
 * Invio delle email del portale. Usa i parametri SMTP delle Impostazioni; se l'host è vuoto le email vanno a
 * Mailpit (container Docker che le cattura e le mostra su http://localhost:8025) e non raggiungono nessuno.
 * Il mittente viene letto a ogni invio, così una modifica nelle Impostazioni vale subito.
 */
@Service
public class MailService {

    /** Sicurezza della connessione SMTP. */
    public enum Security { NONE, STARTTLS, SSL }

    /** Esito di un invio: simulated = consegnata a Mailpit. */
    public record SendResult(boolean simulated, String server) {}

    private static final Logger log = LoggerFactory.getLogger(MailService.class);

    private final SettingsService settings;
    private final String mailpitHost;
    private final int mailpitPort;
    private final String defaultFrom;

    public MailService(SettingsService settings,
                       @Value("${app.mail.mailpit-host:localhost}") String mailpitHost,
                       @Value("${app.mail.mailpit-port:1025}") int mailpitPort,
                       @Value("${app.mail.default-from:JobFinder <noreply@jobfinder.local>}") String defaultFrom) {
        this.settings = settings;
        this.mailpitHost = mailpitHost;
        this.mailpitPort = mailpitPort;
        this.defaultFrom = defaultFrom;
    }

    /** true se l'SMTP non è configurato e le email vanno a Mailpit. */
    public boolean isSimulated() {
        return settings.get(SettingsService.SMTP_HOST).isEmpty();
    }

    /** Invia un'email HTML con alternativa in testo semplice. Lancia MailException se il server la rifiuta. */
    public SendResult send(String to, String subject, String html, String text) {
        JavaMailSenderImpl sender = sender();
        try {
            MimeMessage message = sender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            String from = settings.get(SettingsService.SMTP_FROM).orElse(defaultFrom);
            helper.setFrom(InternetAddress.parse(from)[0]);
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(text, html);
            sender.send(message);
        } catch (MailException e) {
            throw e;
        } catch (Exception e) {
            throw new MailException(describe(e), e);
        }
        boolean simulated = isSimulated();
        String server = sender.getHost() + ":" + sender.getPort();
        log.info("Email \"{}\" inviata a {} tramite {}{}", subject, to, server, simulated ? " (Mailpit)" : "");
        return new SendResult(simulated, server);
    }

    private JavaMailSenderImpl sender() {
        JavaMailSenderImpl s = new JavaMailSenderImpl();
        s.setDefaultEncoding("UTF-8");
        Properties p = s.getJavaMailProperties();
        p.put("mail.smtp.connectiontimeout", "10000");
        p.put("mail.smtp.timeout", "15000");
        p.put("mail.smtp.writetimeout", "15000");

        var host = settings.get(SettingsService.SMTP_HOST);
        if (host.isEmpty()) {
            s.setHost(mailpitHost);
            s.setPort(mailpitPort);
            return s;
        }
        Security security = security(settings.get(SettingsService.SMTP_SECURITY).orElse("STARTTLS"));
        s.setHost(host.get());
        s.setPort(settings.getInt(SettingsService.SMTP_PORT, security == Security.SSL ? 465 : 587));
        settings.get(SettingsService.SMTP_USERNAME).ifPresent(u -> {
            s.setUsername(u);
            settings.get(SettingsService.SMTP_PASSWORD).ifPresent(s::setPassword);
            p.put("mail.smtp.auth", "true");
        });
        switch (security) {
            case STARTTLS -> {
                p.put("mail.smtp.starttls.enable", "true");
                p.put("mail.smtp.starttls.required", "true");
            }
            case SSL -> p.put("mail.smtp.ssl.enable", "true");
            case NONE -> { }
        }
        return s;
    }

    public static Security security(String value) {
        try {
            return Security.valueOf(value.trim().toUpperCase());
        } catch (Exception e) {
            return Security.STARTTLS;
        }
    }

    /** Messaggio comprensibile per gli errori più comuni. */
    private static String describe(Exception e) {
        Throwable root = e;
        while (root.getCause() != null && root.getCause() != root) root = root.getCause();
        String name = root.getClass().getSimpleName();
        String msg = root.getMessage() == null ? name : root.getMessage();
        if (e instanceof org.springframework.mail.MailAuthenticationException || msg.contains("535") || msg.contains("Authentication")) {
            return "Il server ha rifiutato utente o password";
        }
        if (name.contains("UnknownHost")) return "Server SMTP non trovato: " + msg;
        if (name.contains("Connect") || name.contains("SocketTimeout")) return "Impossibile collegarsi al server SMTP: " + msg;
        if (name.contains("SSL") || msg.contains("SSL")) return "Errore di cifratura (controlla porta e sicurezza): " + msg;
        return "Invio non riuscito: " + msg;
    }
}
