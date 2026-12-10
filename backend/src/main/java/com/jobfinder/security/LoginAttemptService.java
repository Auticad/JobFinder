package com.jobfinder.security;

import com.jobfinder.common.ApiException;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Protezione dai tentativi ripetuti di indovinare una password.
 * Dopo {@code max-per-user} accessi falliti sullo stesso username nella finestra (default 5 in 15 minuti),
 * oppure {@code max-per-ip} dallo stesso indirizzo (default 20), il login viene rifiutato con 429 fino a
 * quando i tentativi più vecchi escono dalla finestra. Un accesso riuscito azzera il conteggio dell'utente.
 * I contatori stanno in memoria: con una sola istanza del backend è sufficiente.
 */
@Service
public class LoginAttemptService {

    private final int maxPerUser;
    private final int maxPerIp;
    private final Duration window;
    private final Clock clock;
    private final Map<String, Deque<Instant>> failures = new ConcurrentHashMap<>();

    @Autowired
    public LoginAttemptService(@Value("${app.login.max-per-user:5}") int maxPerUser,
                               @Value("${app.login.max-per-ip:20}") int maxPerIp,
                               @Value("${app.login.window-minutes:15}") long windowMinutes) {
        this(maxPerUser, maxPerIp, Duration.ofMinutes(windowMinutes), Clock.systemUTC());
    }

    LoginAttemptService(int maxPerUser, int maxPerIp, Duration window, Clock clock) {
        this.maxPerUser = maxPerUser;
        this.maxPerIp = maxPerIp;
        this.window = window;
        this.clock = clock;
    }

    /** Da chiamare prima di verificare la password: lancia 429 se l'utente o l'indirizzo sono bloccati. */
    public void checkAllowed(String username, String ip) {
        long wait = Math.max(secondsLeft(userKey(username), maxPerUser), secondsLeft(ipKey(ip), maxPerIp));
        if (wait > 0) {
            long minutes = Math.max(1, (wait + 59) / 60);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Troppi tentativi di accesso falliti: riprova tra " + minutes + (minutes == 1 ? " minuto" : " minuti"));
        }
    }

    public void failed(String username, String ip) {
        add(userKey(username));
        add(ipKey(ip));
    }

    public void succeeded(String username) {
        failures.remove(userKey(username));
    }

    private static String userKey(String username) {
        return "u:" + (username == null ? "" : username.trim().toLowerCase(Locale.ROOT));
    }

    private static String ipKey(String ip) {
        return "ip:" + (ip == null ? "" : ip);
    }

    private void add(String key) {
        Deque<Instant> q = failures.computeIfAbsent(key, k -> new ArrayDeque<>());
        synchronized (q) {
            prune(q);
            q.addLast(clock.instant());
        }
    }

    /** Secondi di attesa se la chiave ha raggiunto il limite, altrimenti 0. */
    private long secondsLeft(String key, int max) {
        Deque<Instant> q = failures.get(key);
        if (q == null) return 0;
        synchronized (q) {
            prune(q);
            if (q.size() < max) return 0;
            // si torna sotto il limite quando esce dalla finestra il tentativo che lo ha fatto raggiungere
            Instant oldestRelevant = q.stream().skip(q.size() - max).findFirst().orElse(clock.instant());
            return Math.max(1, Duration.between(clock.instant(), oldestRelevant.plus(window)).toSeconds());
        }
    }

    private void prune(Deque<Instant> q) {
        Instant limit = clock.instant().minus(window);
        while (!q.isEmpty() && q.peekFirst().isBefore(limit)) q.pollFirst();
    }
}
