package com.jobfinder.notification;

import org.springframework.web.util.HtmlUtils;

/** Cornice HTML semplice e compatibile con i client email (stili in linea, tabelle). */
public final class EmailLayout {
    private EmailLayout() {}

    public static String wrap(String title, String content, String frontendUrl) {
        return wrap(title, content, "Ricevi questa email perché hai attivato le notifiche su JobFinder. "
                + "Puoi cambiarle da <a href=\"" + frontendUrl + "/notifications\" style=\"color:#2453d4\">Notifiche</a>.", true);
    }

    /** Email di servizio (account, password): piè di pagina neutro. */
    public static String account(String title, String content) {
        return wrap(title, content, "Email automatica di JobFinder: non rispondere a questo messaggio.", true);
    }

    private static String wrap(String title, String content, String footer, boolean unused) {
        return """
                <!DOCTYPE html><html lang="it"><body style="margin:0;background:#f4f6fa;font-family:Arial,Helvetica,sans-serif;color:#1b2230">
                <table role="presentation" width="100%%" cellpadding="0" cellspacing="0" style="background:#f4f6fa;padding:24px 0">
                <tr><td align="center">
                <table role="presentation" width="600" cellpadding="0" cellspacing="0" style="max-width:600px;width:100%%;background:#ffffff;border:1px solid #d6dbe4;border-radius:12px">
                <tr><td style="background:#2453d4;color:#ffffff;padding:16px 24px;border-radius:12px 12px 0 0;font-size:18px;font-weight:bold">JobFinder</td></tr>
                <tr><td style="padding:24px">
                <h1 style="font-size:20px;margin:0 0 16px">%s</h1>
                %s
                </td></tr>
                <tr><td style="padding:16px 24px;border-top:1px solid #d6dbe4;font-size:12px;color:#5d6779">
                %s
                </td></tr>
                </table></td></tr></table></body></html>
                """.formatted(HtmlUtils.htmlEscape(title), content, footer);
    }

    public static String button(String href, String label) {
        return "<p style=\"margin:20px 0 0\"><a href=\"" + HtmlUtils.htmlEscape(href)
                + "\" style=\"display:inline-block;background:#2453d4;color:#ffffff;text-decoration:none;"
                + "padding:10px 18px;border-radius:8px;font-weight:bold\">" + HtmlUtils.htmlEscape(label) + "</a></p>";
    }
}
