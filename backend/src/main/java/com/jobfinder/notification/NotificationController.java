package com.jobfinder.notification;

import com.jobfinder.notification.NotificationDtos.*;
import jakarta.validation.Valid;
import org.springframework.security.core.Authentication;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/** Notifiche dell'utente loggato (campanella) e sue preferenze email. */
@RestController
@RequestMapping("/api/notifications")
public class NotificationController {

    private final NotificationService service;
    private final DigestService digest;

    public NotificationController(NotificationService service, DigestService digest) {
        this.service = service;
        this.digest = digest;
    }

    @GetMapping
    public NotificationList list(Authentication auth, @RequestParam(defaultValue = "20") int limit) {
        return service.list(auth.getName(), limit);
    }

    @GetMapping("/unread-count")
    public UnreadCount unread(Authentication auth) {
        return new UnreadCount(service.unread(auth.getName()));
    }

    @PostMapping("/{id}/read")
    public void read(Authentication auth, @PathVariable long id) {
        service.markRead(auth.getName(), id);
    }

    @PostMapping("/read-all")
    public Map<String, Integer> readAll(Authentication auth) {
        return Map.of("updated", service.markAllRead(auth.getName()));
    }

    @GetMapping("/settings")
    public NotificationSettings settings(Authentication auth) {
        return service.settings(auth.getName());
    }

    @PutMapping("/settings")
    public NotificationSettings updateSettings(Authentication auth, @Valid @RequestBody NotificationSettingsUpdate body) {
        return service.updateSettings(auth.getName(), body);
    }

    /** Invia subito il riepilogo (annunci dall'ultimo riepilogo), utile per provarlo. */
    @PostMapping("/digest/send")
    public DigestResult sendDigest(Authentication auth) {
        return digest.sendNow(auth.getName());
    }
}
