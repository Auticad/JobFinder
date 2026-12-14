package com.jobfinder.notification;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.time.LocalDateTime;
import java.util.List;

public final class NotificationDtos {
    private NotificationDtos() {}

    public record NotificationItem(Long id, String type, String title, String body, String link, Long robotId,
                                   LocalDateTime createdAt, boolean read) {}

    public record NotificationList(List<NotificationItem> items, long unread) {}

    public record UnreadCount(long unread) {}

    /** Preferenze dell'utente; mailSimulated dice se le email finiscono in Mailpit. */
    public record NotificationSettings(boolean emailDigest, int digestHour, boolean emailFailures,
                                       LocalDateTime lastDigestAt, String email, boolean mailSimulated,
                                       int stalledDays, boolean emailReminders) {}

    /**
     * stalledDays: giorni senza novità dopo i quali una candidatura aperta è «ferma» (0 = nessun avviso);
     * emailReminders: promemoria di colloquio e candidature ferme anche per email. I due campi sono facoltativi:
     * se mancano restano quelli di prima.
     */
    public record NotificationSettingsUpdate(@NotNull Boolean emailDigest,
                                             @NotNull @Min(0) @Max(23) Integer digestHour,
                                             @NotNull Boolean emailFailures,
                                             @Min(0) @Max(365) Integer stalledDays,
                                             Boolean emailReminders) {}

    public record DigestResult(boolean sent, int ads, int robots, boolean simulated, String message) {}
}
