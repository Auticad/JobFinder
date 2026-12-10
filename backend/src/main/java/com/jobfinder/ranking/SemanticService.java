package com.jobfinder.ranking;

import com.jobfinder.ads.AdDtos.AdItem;
import com.jobfinder.ads.AdDtos.AdSearchQuery;
import com.jobfinder.ads.AdSearchService;
import com.jobfinder.ai.AiConsentService;
import com.jobfinder.ai.AiService;
import com.jobfinder.ai.EmbeddingClient;
import com.jobfinder.candidate.CandidateProfileService;
import com.jobfinder.candidate.CandidateProfileService.Profile;
import com.jobfinder.candidate.SkillTerms;
import com.jobfinder.common.ApiException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.sql.Array;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Affinità semantica tra il profilo e gli annunci (Fase 7, facoltativa).
 * <p>
 * Il testo del profilo (titolo, ruoli, competenze, riepilogo) e quello degli annunci (titolo e descrizione) si
 * trasformano in vettori con il servizio di embeddings; il coseno si calcola qui, sui vettori salvati in PostgreSQL.
 * I vettori si calcolano <b>solo</b> quando l'utente preme «Calcola le affinità» (mai durante la lettura della
 * lista), solo con il suo consenso, e solo per gli annunci mancanti o cambiati.
 * <p>
 * Il valore del criterio è la posizione dell'annuncio tra i tuoi annunci (percentile del coseno), non il coseno: la
 * scala dei coseni dipende dal modello e non ha soglie universali. Per questo è un valore relativo e va dichiarato.
 */
@Service
public class SemanticService {

    /** Scopo del consenso: separato da quello dell'IA di testo, perché è un invio diverso verso un servizio diverso. */
    public static final String CONSENT_PURPOSE = "EMBEDDINGS_OPENAI";
    static final int BATCH = 50;
    static final int DISMISSED_CAP = 200;

    public record Status(boolean available, String unavailableReason, boolean consentGranted, String model,
                         boolean profileReady, int adsTotal, int adsReady, int adsPending, int maxPerRefresh, int minReference,
                         String policyVersion) {}

    public record RefreshResult(int embeddedAds, boolean profileEmbedded, int remaining, int tokens, double costUsd) {}

    private final EmbeddingClient client;
    private final AiConsentService consents;
    private final AiService ai;
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate njdbc;
    private final AdSearchService ads;
    private final CandidateProfileService profiles;
    private final int maxPerRefresh;
    private final int minReference;
    private final int maxAds;
    private final int adChars;
    private final Set<Long> running = ConcurrentHashMap.newKeySet();

    public SemanticService(EmbeddingClient client, AiConsentService consents, AiService ai, JdbcTemplate jdbc,
                           NamedParameterJdbcTemplate njdbc, AdSearchService ads, CandidateProfileService profiles,
                           @Value("${app.semantic.max-per-refresh:200}") int maxPerRefresh,
                           @Value("${app.semantic.min-reference:10}") int minReference,
                           @Value("${app.ranking.max-ads:1000}") int maxAds,
                           @Value("${app.semantic.ad-chars:3000}") int adChars) {
        this.client = client;
        this.consents = consents;
        this.ai = ai;
        this.jdbc = jdbc;
        this.njdbc = njdbc;
        this.ads = ads;
        this.profiles = profiles;
        this.maxPerRefresh = Math.max(1, maxPerRefresh);
        this.minReference = Math.max(2, minReference);
        this.maxAds = Math.max(1, maxAds);
        this.adChars = Math.max(200, adChars);
    }

    // ---------- testi inviati ----------

    /**
     * Il testo del profilo che parte verso il servizio di embeddings: solo titolo, ruoli, nomi delle competenze e riepilogo.
     * Mai le esperienze, gli alias, il nome, la email né le preferenze.
     */
    static String profileText(Profile p) {
        List<String> rows = new ArrayList<>();
        if (has(p.headline())) rows.add("Titolo professionale: " + p.headline().strip());
        if (p.desiredRoles() != null && !p.desiredRoles().isEmpty()) rows.add("Ruoli desiderati: " + String.join(", ", p.desiredRoles()));
        List<String> names = SkillTerms.names(p.skills());
        if (!names.isEmpty()) rows.add("Competenze: " + String.join(", ", names));
        if (has(p.summary())) rows.add("Riepilogo: " + cut(p.summary().strip(), 3000));
        return String.join("\n", rows);
    }

    /** Il testo di un annuncio: titolo e descrizione, senza azienda né località (non aiutano il confronto di significato). */
    static String adText(String title, String description, int chars) {
        String t = title == null ? "" : title.strip();
        String d = description == null ? "" : cut(description.strip(), chars);
        return d.isEmpty() ? t : t + "\n" + d;
    }

    private static boolean has(String s) {
        return s != null && !s.isBlank();
    }

    private static String cut(String s, int max) {
        return s.length() <= max ? s : s.substring(0, max);
    }

    private String hash(String text) {
        try {
            byte[] d = MessageDigest.getInstance("SHA-256").digest((client.model() + "\n" + text).getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(d);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    // ---------- stato e consenso ----------

    public Status status(String username) {
        long userId = ads.userId(username);
        List<Long> ids = referenceIds(username);
        Map<Long, String> stored = storedHashes(ids);
        Map<Long, String> texts = adTexts(ids);
        int ready = 0;
        for (Long id : ids) {
            String expected = texts.containsKey(id) ? hash(texts.get(id)) : null;
            if (expected != null && expected.equals(stored.get(id))) ready++;
        }
        String profileText = profileText(profiles.get(userId));
        boolean profileReady = has(profileText) && profileHash(userId).map(h -> h.equals(hash(profileText))).orElse(false);
        return new Status(client.available(), client.available() ? null : client.unavailableReason(),
                consents.isGranted(userId, CONSENT_PURPOSE), client.model(), profileReady, ids.size(), ready,
                ids.size() - ready, maxPerRefresh, minReference, AiConsentService.POLICY_VERSION);
    }

    /** Vero se ci sono il consenso e il vettore del profilo: il criterio può funzionare. */
    public boolean isReady(long userId) {
        return consents.isGranted(userId, CONSENT_PURPOSE) && profileVector(userId) != null;
    }

    public Status setConsent(String username, boolean granted) {
        long userId = ads.userId(username);
        if (granted) {
            consents.grant(userId, CONSENT_PURPOSE);
        } else {
            consents.revoke(userId, CONSENT_PURPOSE);
            // il vettore del profilo deriva dai suoi dati: senza consenso non resta
            jdbc.update("DELETE FROM profile_embeddings WHERE user_id = ?", userId);
        }
        return status(username);
    }

    // ---------- calcolo dei vettori ----------

    /** Calcola il vettore del profilo (se mancante o cambiato) e quelli degli annunci mancanti o cambiati, fino al tetto. */
    public RefreshResult refresh(String username) {
        long userId = ads.userId(username);
        if (!consents.isGranted(userId, CONSENT_PURPOSE)) {
            throw new ApiException(HttpStatus.FORBIDDEN,
                    "Per calcolare le affinità devi prima acconsentire all'invio dei testi al servizio di IA");
        }
        if (!client.available()) throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, client.unavailableReason());
        if (ai.budgetExhausted()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE,
                    "Il budget mensile per l'IA è esaurito: le funzioni torneranno disponibili il mese prossimo");
        }
        String profileText = profileText(profiles.get(userId));
        if (!has(profileText)) {
            throw ApiException.badRequest("Compila il profilo: servono almeno titolo, ruoli, competenze o riepilogo");
        }
        if (!running.add(userId)) {
            throw new ApiException(HttpStatus.CONFLICT, "Un calcolo è già in corso: attendi che finisca");
        }
        try {
            List<Long> ids = new ArrayList<>(new LinkedHashSet<>(referenceIds(username)));
            ids.addAll(dismissedIds(username, ids));
            Map<Long, String> texts = adTexts(ids);
            Map<Long, String> stored = storedHashes(ids);
            List<Long> pending = new ArrayList<>();
            for (Long id : ids) {
                String t = texts.get(id);
                if (t != null && !hash(t).equals(stored.get(id))) pending.add(id);
            }
            List<Long> todo = pending.size() > maxPerRefresh ? pending.subList(0, maxPerRefresh) : pending;

            int tokens = 0;
            long cost = 0;
            boolean profileEmbedded = false;
            String pHash = hash(profileText);
            if (!profileHash(userId).map(pHash::equals).orElse(false)) {
                EmbeddingClient.Result r = client.embed(List.of(profileText));
                saveProfile(userId, pHash, r.vectors().get(0), r.model());
                tokens += r.totalTokens();
                cost += record(userId, r);
                profileEmbedded = true;
            }
            int embedded = 0;
            for (int i = 0; i < todo.size(); i += BATCH) {
                List<Long> batch = todo.subList(i, Math.min(i + BATCH, todo.size()));
                List<String> inputs = batch.stream().map(texts::get).toList();
                EmbeddingClient.Result r = client.embed(inputs);
                for (int k = 0; k < batch.size(); k++) saveAd(batch.get(k), hash(inputs.get(k)), r.vectors().get(k), r.model());
                tokens += r.totalTokens();
                cost += record(userId, r);
                embedded += batch.size();
            }
            return new RefreshResult(embedded, profileEmbedded, pending.size() - embedded, tokens, cost / 1_000_000.0);
        } finally {
            running.remove(userId);
        }
    }

    private long record(long userId, EmbeddingClient.Result r) {
        long cost = client.costMicroUsd(r.totalTokens());
        ai.recordEmbeddingUsage(userId, "openai", r.model(), r.totalTokens(), cost);
        return cost;
    }

    // ---------- lettura per la classifica ----------

    /** Il contesto per valutare l'affinità di alcuni annunci: vettore del profilo, vettori degli annunci e distribuzione di riferimento. */
    public Context context(String username, Collection<Long> adIds) {
        long userId = ads.userId(username);
        float[] profile = profileVector(userId);
        List<Long> reference = referenceIds(username);
        Set<Long> all = new LinkedHashSet<>(reference);
        all.addAll(adIds);
        Map<Long, float[]> vectors = vectors(all);
        double[] cos = new double[reference.size()];
        int n = 0;
        if (profile != null) {
            for (Long id : reference) {
                double c = Vectors.cosine(profile, vectors.get(id));
                if (!Double.isNaN(c)) cos[n++] = c;
            }
        }
        double[] sorted = Vectors.sortedCopy(java.util.Arrays.copyOf(cos, n));
        boolean consent = consents.isGranted(userId, CONSENT_PURPOSE);
        return new Context(profile, vectors, sorted, minReference, consent);
    }

    public static final class Context {
        private final float[] profile;
        private final Map<Long, float[]> vectors;
        private final double[] referenceSorted;
        private final int minReference;
        private final boolean consent;

        Context(float[] profile, Map<Long, float[]> vectors, double[] referenceSorted, int minReference, boolean consent) {
            this.profile = profile;
            this.vectors = vectors;
            this.referenceSorted = referenceSorted;
            this.minReference = minReference;
            this.consent = consent;
        }

        public com.jobfinder.ranking.AdScorer.Semantic of(long adId) {
            if (profile == null) {
                return com.jobfinder.ranking.AdScorer.Semantic.unknown(consent
                        ? "Il vettore del tuo profilo non è ancora calcolato: usa «Calcola le affinità» nella pagina Classifica."
                        : "Serve il tuo consenso e il calcolo delle affinità nella pagina Classifica.");
            }
            float[] v = vectors.get(adId);
            if (v == null) {
                return com.jobfinder.ranking.AdScorer.Semantic.unknown(
                        "Per questo annuncio l'affinità non è ancora calcolata: usa «Calcola le affinità» nella pagina Classifica.");
            }
            double c = Vectors.cosine(profile, v);
            if (Double.isNaN(c)) {
                return com.jobfinder.ranking.AdScorer.Semantic.unknown("Il vettore dell'annuncio non è confrontabile con quello del profilo.");
            }
            if (referenceSorted.length < minReference) {
                return com.jobfinder.ranking.AdScorer.Semantic.unknown("Servono almeno " + minReference
                        + " annunci con affinità calcolata per confrontare: ora ce ne sono " + referenceSorted.length + ".");
            }
            return new com.jobfinder.ranking.AdScorer.Semantic(c, Vectors.percentile(c, referenceSorted), referenceSorted.length, null);
        }

        public double[] referenceSorted() {
            return referenceSorted;
        }

        public float[] vector(long adId) {
            return vectors.get(adId);
        }

        public float[] profile() {
            return profile;
        }
    }

    // ---------- accesso ai dati ----------

    /** Gli annunci di riferimento: quelli attivi dell'utente (stessa regola della lista), fino al tetto della classifica. */
    private List<Long> referenceIds(String username) {
        return ads.candidates(username, query("active"), maxAds).items().stream().map(AdItem::id).toList();
    }

    private List<Long> dismissedIds(String username, List<Long> already) {
        Set<Long> have = new LinkedHashSet<>(already);
        List<Long> out = new ArrayList<>();
        for (AdItem a : ads.candidates(username, query("dismissed"), DISMISSED_CAP).items()) {
            if (!have.contains(a.id())) out.add(a.id());
        }
        return out;
    }

    private static AdSearchQuery query(String state) {
        return new AdSearchQuery(null, null, null, null, null, null, state, null, 0, 1);
    }

    private Map<Long, String> adTexts(List<Long> ids) {
        Map<Long, String> out = new LinkedHashMap<>();
        if (ids.isEmpty()) return out;
        njdbc.query("""
                SELECT id, title, left(COALESCE(description_full, description_excerpt, ''), :chars) AS body
                FROM job_ads WHERE id IN (:ids)
                """, new MapSqlParameterSource().addValue("ids", ids).addValue("chars", adChars),
                rs -> {
                    out.put(rs.getLong("id"), adText(rs.getString("title"), rs.getString("body"), adChars));
                });
        return out;
    }

    private Map<Long, String> storedHashes(List<Long> ids) {
        Map<Long, String> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        njdbc.query("SELECT job_ad_id, text_hash FROM ad_embeddings WHERE model = :model AND job_ad_id IN (:ids)",
                new MapSqlParameterSource().addValue("ids", ids).addValue("model", client.model()),
                rs -> {
                    out.put(rs.getLong(1), rs.getString(2).strip());
                });
        return out;
    }

    Map<Long, float[]> vectors(Collection<Long> ids) {
        Map<Long, float[]> out = new HashMap<>();
        if (ids.isEmpty()) return out;
        njdbc.query("SELECT job_ad_id, vector FROM ad_embeddings WHERE model = :model AND job_ad_id IN (:ids)",
                new MapSqlParameterSource().addValue("ids", ids).addValue("model", client.model()),
                rs -> {
                    out.put(rs.getLong(1), toFloats(rs.getArray(2)));
                });
        return out;
    }

    private float[] profileVector(long userId) {
        List<float[]> rows = jdbc.query("SELECT vector FROM profile_embeddings WHERE user_id = ? AND model = ?",
                (rs, i) -> toFloats(rs.getArray(1)), userId, client.model());
        return rows.isEmpty() ? null : rows.get(0);
    }

    private java.util.Optional<String> profileHash(long userId) {
        List<String> rows = jdbc.query("SELECT text_hash FROM profile_embeddings WHERE user_id = ? AND model = ?",
                (rs, i) -> rs.getString(1).strip(), userId, client.model());
        return rows.stream().findFirst();
    }

    private static float[] toFloats(Array a) throws java.sql.SQLException {
        Object raw = a.getArray();
        if (raw instanceof Float[] boxed) {
            float[] v = new float[boxed.length];
            for (int i = 0; i < v.length; i++) v[i] = boxed[i];
            return v;
        }
        if (raw instanceof Number[] nums) {
            float[] v = new float[nums.length];
            for (int i = 0; i < v.length; i++) v[i] = nums[i].floatValue();
            return v;
        }
        throw new IllegalStateException("Vettore in un formato inatteso");
    }

    private void saveAd(long adId, String hash, float[] v, String model) {
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO ad_embeddings (job_ad_id, model, text_hash, dims, vector) VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (job_ad_id) DO UPDATE SET model = EXCLUDED.model, text_hash = EXCLUDED.text_hash,
                        dims = EXCLUDED.dims, vector = EXCLUDED.vector, created_at = NOW()
                    """);
            ps.setLong(1, adId);
            ps.setString(2, model);
            ps.setString(3, hash);
            ps.setInt(4, v.length);
            ps.setArray(5, con.createArrayOf("float4", box(v)));
            return ps;
        });
    }

    private void saveProfile(long userId, String hash, float[] v, String model) {
        jdbc.update(con -> {
            var ps = con.prepareStatement("""
                    INSERT INTO profile_embeddings (user_id, model, text_hash, dims, vector) VALUES (?, ?, ?, ?, ?)
                    ON CONFLICT (user_id) DO UPDATE SET model = EXCLUDED.model, text_hash = EXCLUDED.text_hash,
                        dims = EXCLUDED.dims, vector = EXCLUDED.vector, created_at = NOW()
                    """);
            ps.setLong(1, userId);
            ps.setString(2, model);
            ps.setString(3, hash);
            ps.setInt(4, v.length);
            ps.setArray(5, con.createArrayOf("float4", box(v)));
            return ps;
        });
    }

    private static Float[] box(float[] v) {
        Float[] out = new Float[v.length];
        for (int i = 0; i < v.length; i++) out[i] = v[i];
        return out;
    }
}
