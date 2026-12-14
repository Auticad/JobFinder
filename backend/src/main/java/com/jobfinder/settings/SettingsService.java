package com.jobfinder.settings;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.util.Optional;

/** Lettura e scrittura delle impostazioni generali (tabella app_settings). */
@Service
public class SettingsService {

    /** Chiavi delle impostazioni usate dal portale. */
    public static final String ADZUNA_APP_ID = "source.ADZUNA.app_id";
    public static final String ADZUNA_APP_KEY = "source.ADZUNA.app_key";
    public static final String JOOBLE_API_KEY = "source.JOOBLE.api_key";
    public static final String ADS_RETENTION_DAYS = "ads.retention_days";
    public static final String SCHEDULER_ENABLED = "scheduler.enabled";
    public static final String SMTP_HOST = "smtp.host";
    public static final String SMTP_PORT = "smtp.port";
    public static final String SMTP_USERNAME = "smtp.username";
    public static final String SMTP_PASSWORD = "smtp.password";
    public static final String SMTP_FROM = "smtp.from";
    public static final String SMTP_SECURITY = "smtp.security";

    private static final Logger log = LoggerFactory.getLogger(SettingsService.class);

    private final JdbcTemplate jdbc;
    private final SecretCipher cipher;

    public SettingsService(JdbcTemplate jdbc, SecretCipher cipher) {
        this.jdbc = jdbc;
        this.cipher = cipher;
    }

    /** Valore in chiaro (decifrato se segreto); vuoto se non impostato o non leggibile. */
    public Optional<String> get(String key) {
        try {
            var row = jdbc.queryForMap("SELECT value, secret FROM app_settings WHERE key = ?", key);
            String value = (String) row.get("value");
            if (value == null || value.isBlank()) return Optional.empty();
            return Optional.of(Boolean.TRUE.equals(row.get("secret")) ? cipher.decrypt(value) : value);
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        } catch (IllegalStateException e) {
            log.warn("Impostazione {} non leggibile: {}", key, e.getMessage());
            return Optional.empty();
        }
    }

    public int getInt(String key, int defaultValue) {
        return get(key).map(v -> {
            try {
                return Integer.parseInt(v.trim());
            } catch (NumberFormatException e) {
                return defaultValue;
            }
        }).orElse(defaultValue);
    }

    public boolean getBoolean(String key, boolean defaultValue) {
        return get(key).map(Boolean::parseBoolean).orElse(defaultValue);
    }

    public boolean isSet(String key) {
        return get(key).isPresent();
    }

    /** Salva il valore; null o vuoto lo cancella. */
    public void set(String key, String value, boolean secret, String username) {
        if (value == null || value.isBlank()) {
            jdbc.update("DELETE FROM app_settings WHERE key = ?", key);
            return;
        }
        String stored = secret ? cipher.encrypt(value.trim()) : value.trim();
        jdbc.update("""
                INSERT INTO app_settings (key, value, secret, updated_at, updated_by) VALUES (?, ?, ?, NOW(), ?)
                ON CONFLICT (key) DO UPDATE SET value = EXCLUDED.value, secret = EXCLUDED.secret,
                    updated_at = NOW(), updated_by = EXCLUDED.updated_by
                """, key, stored, secret, username);
    }

    /** Ultime 4 cifre di un segreto, per mostrare all'admin quale chiave è salvata senza rivelarla. */
    public Optional<String> masked(String key) {
        return get(key).map(v -> v.length() <= 4 ? "••••" : "••••" + v.substring(v.length() - 4));
    }
}
