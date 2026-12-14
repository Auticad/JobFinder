package com.jobfinder.ai;

import com.jobfinder.common.ApiException;
import com.jobfinder.settings.SecretCipher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Unico punto di accesso all'IA per le funzioni del portale. Prima di ogni chiamata applica, in ordine:
 * provider disponibile, consenso dell'utente (se il testo esce dal portale), controllo della dimensione,
 * cache (una risposta già ottenuta non costa e non conta nella quota), quota giornaliera per utente e
 * budget mensile complessivo. Poi registra token e costo.
 */
@Service
public class AiService {

    private static final Logger log = LoggerFactory.getLogger(AiService.class);

    private final Map<String, AiProvider> providers;
    private final String selected;
    private final AiConsentService consents;
    private final JdbcTemplate jdbc;
    private final SecretCipher cipher;
    private final int dailyLimit;
    private final double monthlyBudgetUsd;
    private final int cacheDays;
    private final int maxInputChars;

    public AiService(List<AiProvider> providers, AiConsentService consents, JdbcTemplate jdbc, SecretCipher cipher,
                     @Value("${app.ai.provider:none}") String selected,
                     @Value("${app.ai.daily-limit-per-user:20}") int dailyLimit,
                     @Value("${app.ai.monthly-budget-usd:5}") double monthlyBudgetUsd,
                     @Value("${app.ai.cache-days:30}") int cacheDays,
                     @Value("${app.ai.max-input-chars:60000}") int maxInputChars) {
        this.providers = providers.stream().collect(Collectors.toMap(AiProvider::id, Function.identity()));
        this.selected = selected == null ? "none" : selected.trim().toLowerCase();
        this.consents = consents;
        this.jdbc = jdbc;
        this.cipher = cipher;
        this.dailyLimit = dailyLimit;
        this.monthlyBudgetUsd = monthlyBudgetUsd;
        this.cacheDays = cacheDays;
        this.maxInputChars = maxInputChars;
        if (!this.providers.containsKey(this.selected)) {
            log.warn("app.ai.provider = \"{}\" sconosciuto: le funzioni con IA restano spente", selected);
        }
    }

    /** Stato mostrato all'utente: cosa è attivo, se ha dato il consenso e quanto ha usato. */
    public record Status(String provider, boolean available, String unavailableReason, boolean consentRequired,
                         boolean consentGranted, String consentPolicyVersion, int dailyUsed, int dailyLimit,
                         double monthCostUsd, boolean budgetExhausted) {}

    public Status status(long userId) {
        AiProvider p = provider();
        boolean granted = p.external() && consents.isGranted(userId, consentPurpose(p));
        return new Status(p.id(), p.available(), p.available() ? null : p.unavailableReason(), p.external(), granted,
                AiConsentService.POLICY_VERSION, dailyUsed(userId), dailyLimit,
                monthCostMicro(userId) / 1_000_000.0, budgetExhausted());
    }

    public void grantConsent(long userId) {
        AiProvider p = provider();
        if (!p.external()) throw ApiException.badRequest("Con la configurazione attuale non serve alcun consenso");
        consents.grant(userId, consentPurpose(p));
    }

    /** Revoca il consenso e cancella le risposte in cache dell'utente, derivate dai suoi documenti. */
    public void revokeConsent(long userId) {
        AiProvider p = provider();
        consents.revoke(userId, consentPurpose(p));
        jdbc.update("DELETE FROM ai_cache WHERE user_id = ?", userId);
    }

    public AiResult run(long userId, AiRequest request) {
        AiProvider provider = provider();
        if (!provider.available()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, provider.unavailableReason());
        if (provider.external() && !consents.isGranted(userId, consentPurpose(provider))) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Per usare questa funzione devi prima acconsentire all'invio del testo al servizio di IA");
        }
        AiPrompt prompt = PromptBuilder.build(request);
        if (prompt.system().length() + prompt.user().length() > maxInputChars) {
            throw ApiException.badRequest("Il testo da elaborare è troppo lungo");
        }

        String key = cacheKey(userId, provider, request, prompt);
        Optional<String> cached = cacheGet(key);
        if (cached.isPresent()) {
            recordUsage(userId, provider, request, provider.model(), 0, 0, 0, true);
            return new AiResult(cached.get(), true, provider.id(), provider.model());
        }

        if (dailyUsed(userId) >= dailyLimit) {
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS,
                    "Hai raggiunto il limite giornaliero di richieste all'IA (" + dailyLimit + "): riprova domani");
        }
        if (budgetExhausted()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Il budget mensile per l'IA è esaurito: le funzioni torneranno disponibili il mese prossimo");
        }

        AiCompletion completion = provider.complete(prompt, request.maxOutputTokens());
        recordUsage(userId, provider, request, completion.model(), completion.inputTokens(),
                completion.outputTokens(), provider.costMicroUsd(completion), false);
        cachePut(key, userId, provider, request, completion.text());
        return new AiResult(completion.text(), false, provider.id(), completion.model());
    }

    /**
     * Toglie dalla cache la risposta a una richiesta. Serve quando il chiamante scopre che il testo ricevuto non è
     * utilizzabile: senza questo, ripetere la stessa richiesta restituirebbe all'infinito la stessa risposta inutile.
     */
    public void forget(long userId, AiRequest request) {
        AiProvider provider = provider();
        jdbc.update("DELETE FROM ai_cache WHERE cache_key = ?", cacheKey(userId, provider, request, PromptBuilder.build(request)));
    }

    // ---------- interni ----------

    private AiProvider provider() {
        return providers.getOrDefault(selected, providers.get("none"));
    }

    static String consentPurpose(AiProvider p) {
        return "AI_" + p.id().toUpperCase();
    }

    private int dailyUsed(long userId) {
        // gli embeddings (Fase 7) hanno limiti propri e non consumano la quota delle richieste di testo
        Integer n = jdbc.queryForObject("SELECT COUNT(*) FROM ai_usage WHERE user_id = ? AND cache_hit = FALSE "
                + "AND purpose <> '" + EMBEDDINGS_PURPOSE + "' AND created_at >= CURRENT_DATE", Integer.class, userId);
        return n == null ? 0 : n;
    }

    private long monthCostMicro(long userId) {
        Long n = jdbc.queryForObject("SELECT COALESCE(SUM(cost_micro_usd), 0) FROM ai_usage WHERE user_id = ? "
                + "AND created_at >= date_trunc('month', CURRENT_DATE)", Long.class, userId);
        return n == null ? 0 : n;
    }

    /** Vero se il budget mensile complessivo dell'IA (testo ed embeddings) è esaurito. */
    public boolean budgetExhausted() {
        if (monthlyBudgetUsd <= 0) return false;
        Long n = jdbc.queryForObject("SELECT COALESCE(SUM(cost_micro_usd), 0) FROM ai_usage "
                + "WHERE created_at >= date_trunc('month', CURRENT_DATE)", Long.class);
        return n != null && n >= monthlyBudgetUsd * 1_000_000;
    }

    public static final String EMBEDDINGS_PURPOSE = "EMBEDDINGS";

    /** Registra una chiamata agli embeddings: conta nel budget mensile, non nella quota giornaliera delle richieste di testo. */
    public void recordEmbeddingUsage(long userId, String provider, String model, int tokens, long costMicroUsd) {
        jdbc.update("""
                INSERT INTO ai_usage (user_id, provider, model, purpose, input_tokens, output_tokens, cost_micro_usd, cache_hit)
                VALUES (?, ?, ?, ?, ?, 0, ?, FALSE)
                """, userId, provider, model, EMBEDDINGS_PURPOSE, tokens, costMicroUsd);
    }

    private void recordUsage(long userId, AiProvider p, AiRequest r, String model, int in, int out, long cost,
                             boolean cacheHit) {
        jdbc.update("""
                INSERT INTO ai_usage (user_id, provider, model, purpose, input_tokens, output_tokens, cost_micro_usd, cache_hit)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, userId, p.id(), model, r.purpose(), in, out, cost, cacheHit);
    }

    private Optional<String> cacheGet(String key) {
        try {
            String stored = jdbc.queryForObject(
                    "SELECT response_encrypted FROM ai_cache WHERE cache_key = ? AND expires_at > NOW()", String.class, key);
            return Optional.of(cipher.decrypt(stored));
        } catch (EmptyResultDataAccessException e) {
            return Optional.empty();
        } catch (IllegalStateException e) {
            log.warn("Risposta in cache non leggibile (chiave di cifratura cambiata?): la ignoro");
            return Optional.empty();
        }
    }

    private void cachePut(String key, long userId, AiProvider p, AiRequest r, String text) {
        jdbc.update("""
                INSERT INTO ai_cache (cache_key, user_id, provider, model, prompt_version, response_encrypted, expires_at)
                VALUES (?, ?, ?, ?, ?, ?, NOW() + make_interval(days => ?))
                ON CONFLICT (cache_key) DO UPDATE SET response_encrypted = EXCLUDED.response_encrypted,
                    created_at = NOW(), expires_at = EXCLUDED.expires_at
                """, key, userId, p.id(), p.model(), r.promptVersion(), cipher.encrypt(text), cacheDays);
    }

    static String cacheKey(long userId, AiProvider p, AiRequest r, AiPrompt prompt) {
        String material = String.join("\u0001", String.valueOf(userId), p.id(), p.model(), r.promptVersion(),
                r.purpose(), prompt.system(), prompt.user());
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256")
                    .digest(material.getBytes(StandardCharsets.UTF_8)));
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Scheduled(cron = "${app.ai.cleanup-cron:0 20 4 * * *}")
    public void deleteExpiredCache() {
        int n = jdbc.update("DELETE FROM ai_cache WHERE expires_at < NOW()");
        if (n > 0) log.info("Rimosse {} risposte IA scadute dalla cache", n);
    }
}
