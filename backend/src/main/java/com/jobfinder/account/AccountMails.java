package com.jobfinder.account;

import com.jobfinder.mail.MailService;
import com.jobfinder.notification.EmailLayout;
import com.jobfinder.user.User;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;
import org.springframework.web.util.HtmlUtils;

/** Email legate all'account: benvenuto con password temporanea, password reimpostata, recupero password. */
@Component
public class AccountMails {

    private final MailService mail;
    private final String frontendUrl;

    public AccountMails(MailService mail, @Value("${app.frontend-url:http://localhost:3000}") String frontendUrl) {
        this.mail = mail;
        this.frontendUrl = frontendUrl.replaceAll("/+$", "");
    }

    public MailService.SendResult welcome(User u, String tempPassword) {
        return credentials(u, tempPassword, "Benvenuto in JobFinder",
                "è stato creato il tuo account su JobFinder.");
    }

    public MailService.SendResult passwordReset(User u, String tempPassword) {
        return credentials(u, tempPassword, "La tua password è stata reimpostata",
                "l'amministratore ha reimpostato la tua password di JobFinder.");
    }

    private MailService.SendResult credentials(User u, String tempPassword, String title, String what) {
        String hello = "Ciao" + (u.getFirstName() != null ? " " + u.getFirstName() : "") + ",";
        String html = "<p>" + esc(hello) + " " + esc(what) + "</p>"
                + "<table role=\"presentation\" cellpadding=\"6\" style=\"background:#f4f6fa;border-radius:8px;margin:12px 0\">"
                + "<tr><td>Username</td><td><strong>" + esc(u.getUsername()) + "</strong></td></tr>"
                + "<tr><td>Password temporanea</td><td><strong style=\"font-family:monospace;font-size:15px\">"
                + esc(tempPassword) + "</strong></td></tr></table>"
                + "<p>Al primo accesso ti verrà chiesto di scegliere una nuova password.</p>"
                + EmailLayout.button(frontendUrl + "/login", "Accedi a JobFinder");
        String text = hello + " " + what + "\n\nUsername: " + u.getUsername() + "\nPassword temporanea: " + tempPassword
                + "\n\nAl primo accesso ti verrà chiesto di scegliere una nuova password.\n" + frontendUrl + "/login";
        return mail.send(u.getEmail(), title.startsWith("Benvenuto") ? title : "JobFinder: " + title.toLowerCase(), EmailLayout.account(title, html), text);
    }

    public void recovery(User u, String token, int validMinutes) {
        String link = frontendUrl + "/reset-password?token=" + token;
        String hello = "Ciao" + (u.getFirstName() != null ? " " + u.getFirstName() : "") + ",";
        String html = "<p>" + esc(hello) + " abbiamo ricevuto una richiesta di recupero della password per l'utente <strong>"
                + esc(u.getUsername()) + "</strong>.</p>"
                + "<p>Il link vale " + validMinutes + " minuti e si può usare una sola volta.</p>"
                + EmailLayout.button(link, "Scegli una nuova password")
                + "<p style=\"font-size:13px;color:#5d6779;margin-top:20px\">Se non sei stato tu, ignora questa email: "
                + "la tua password resta quella di prima.</p>";
        String text = hello + " abbiamo ricevuto una richiesta di recupero della password per l'utente " + u.getUsername()
                + ".\nIl link vale " + validMinutes + " minuti e si può usare una sola volta:\n" + link
                + "\n\nSe non sei stato tu, ignora questa email.";
        mail.send(u.getEmail(), "JobFinder: recupero password", EmailLayout.account("Recupero password", html), text);
    }

    private static String esc(String s) {
        return s == null ? "" : HtmlUtils.htmlEscape(s);
    }
}
