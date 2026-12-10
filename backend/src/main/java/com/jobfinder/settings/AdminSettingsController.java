package com.jobfinder.settings;

import com.jobfinder.common.ApiException;
import com.jobfinder.engine.AdCleanupService;
import com.jobfinder.engine.connector.FetchedAd;
import com.jobfinder.engine.connector.JoobleConnector;
import com.jobfinder.engine.connector.RobotQueryConnector;
import com.jobfinder.source.JobSource;
import com.jobfinder.source.JobSourceRepository;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Impostazioni generali, solo per l'admin (vedi SecurityConfig): fonti, chiavi API, esecuzioni, pulizia. */
@RestController
@RequestMapping("/api/admin/settings")
public class AdminSettingsController {

    /** Campo di credenziale di una fonte. */
    public record CredentialField(String name, String label, String settingKey) {}

    /** Credenziali richieste da ciascuna fonte con chiave. */
    static final Map<String, List<CredentialField>> CREDENTIALS = Map.of(
            "ADZUNA", List.of(
                    new CredentialField("appId", "App ID", SettingsService.ADZUNA_APP_ID),
                    new CredentialField("appKey", "App Key", SettingsService.ADZUNA_APP_KEY)),
            "JOOBLE", List.of(
                    new CredentialField("apiKey", "Chiave API (da it.jooble.org)", SettingsService.JOOBLE_API_KEY)));

    public static final int DEFAULT_RETENTION_DAYS = 90;

    public record CredentialStatus(String name, String label, boolean configured, String masked) {}

    public record SourceSettings(String code, String name, String description, boolean requiresKey, boolean enabled,
                                 boolean available, List<CredentialStatus> credentials, String usage) {}

    public record GeneralSettings(boolean schedulerEnabled, int retentionDays) {}

    public record SettingsResponse(List<SourceSettings> sources, GeneralSettings general) {}

    /** credentials: campo assente o null = invariato, stringa vuota = cancella. */
    public record SourceUpdate(Boolean enabled, Map<String, String> credentials) {}

    public record GeneralUpdate(boolean schedulerEnabled, @Min(7) @Max(3650) int retentionDays) {}

    public record TestResult(boolean ok, String message, int adsFound) {}

    private final JobSourceRepository sources;
    private final SettingsService settings;
    private final JdbcTemplate jdbc;
    private final Map<String, RobotQueryConnector> queryConnectors;
    private final JoobleConnector jooble;
    private final AdCleanupService cleanup;

    public AdminSettingsController(JobSourceRepository sources, SettingsService settings, JdbcTemplate jdbc,
                                   List<RobotQueryConnector> queryConnectors, JoobleConnector jooble,
                                   AdCleanupService cleanup) {
        this.jooble = jooble;
        this.cleanup = cleanup;
        this.sources = sources;
        this.settings = settings;
        this.jdbc = jdbc;
        this.queryConnectors = queryConnectors.stream()
                .collect(Collectors.toMap(RobotQueryConnector::code, Function.identity()));
    }

    @GetMapping
    public SettingsResponse get() {
        return new SettingsResponse(sourceSettings(), general());
    }

    @PutMapping("/sources/{code}")
    public SourceSettings updateSource(@PathVariable String code, @RequestBody SourceUpdate req,
                                       @AuthenticationPrincipal UserDetails user) {
        JobSource source = sources.findById(code).orElseThrow(() -> ApiException.notFound("Fonte non trovata"));
        if (req.credentials() != null) {
            Map<String, CredentialField> fields = CREDENTIALS.getOrDefault(code, List.of()).stream()
                    .collect(Collectors.toMap(CredentialField::name, Function.identity()));
            req.credentials().forEach((name, value) -> {
                CredentialField f = fields.get(name);
                if (f == null) throw ApiException.badRequest("Campo non previsto per " + source.getName() + ": " + name);
                if (value != null) settings.set(f.settingKey(), value, true, user.getUsername());
            });
        }
        if (req.enabled() != null) {
            jdbc.update("UPDATE job_sources SET enabled = ? WHERE code = ?", req.enabled(), code);
        }
        return sourceSettings().stream().filter(s -> s.code().equals(code)).findFirst().orElseThrow();
    }

    /** Prova la fonte con una ricerca di esempio ("developer" in Italia), senza usare la cache. */
    @PostMapping("/sources/{code}/test")
    public TestResult testSource(@PathVariable String code) {
        RobotQueryConnector connector = queryConnectors.get(code);
        if (connector == null) {
            return new TestResult(false, "Per questa fonte non c'è una prova di connessione", 0);
        }
        try {
            List<FetchedAd> ads = connector.test();
            return new TestResult(true, "Connessione riuscita: " + ads.size() + " annunci di prova (\"developer\", Italia)",
                    ads.size());
        } catch (Exception e) {
            return new TestResult(false, e.getMessage(), 0);
        }
    }

    @PutMapping("/general")
    public GeneralSettings updateGeneral(@Valid @RequestBody GeneralUpdate req, @AuthenticationPrincipal UserDetails user) {
        settings.set(SettingsService.SCHEDULER_ENABLED, String.valueOf(req.schedulerEnabled()), false, user.getUsername());
        settings.set(SettingsService.ADS_RETENTION_DAYS, String.valueOf(req.retentionDays()), false, user.getUsername());
        return general();
    }

    /** Esegue subito la pulizia degli annunci vecchi (normalmente parte di notte). */
    @PostMapping("/cleanup")
    public AdCleanupService.CleanupResult runCleanup() {
        return cleanup.run();
    }

    private GeneralSettings general() {
        return new GeneralSettings(settings.getBoolean(SettingsService.SCHEDULER_ENABLED, true),
                settings.getInt(SettingsService.ADS_RETENTION_DAYS, DEFAULT_RETENTION_DAYS));
    }

    private String usage(String code) {
        return switch (code) {
            case "JOOBLE" -> "Richieste usate oggi: " + jooble.usedToday() + " su 100 (il portale si ferma a 90)";
            case "ADZUNA" -> "Limiti del piano: visibili nel tuo account su developer.adzuna.com";
            case "SUBITO" -> "Fino a 5 pagine per ricerca. Il robots.txt di Subito vieta l'accesso automatico: accendila solo con il loro permesso";
            case "LINKEDIN" -> "Fino a 10 pagine per ricerca. Il robots.txt di LinkedIn vieta l'accesso automatico: accendila solo con il loro permesso; se LinkedIn limita "
                    + "le richieste il robot si ferma e tiene gli annunci già letti";
            default -> null;
        };
    }

    private List<SourceSettings> sourceSettings() {
        List<SourceSettings> list = new ArrayList<>();
        for (JobSource s : sources.findAll(org.springframework.data.domain.Sort.by("sortOrder"))) {
            List<CredentialStatus> creds = CREDENTIALS.getOrDefault(s.getCode(), List.of()).stream()
                    .map(f -> new CredentialStatus(f.name(), f.label(), settings.isSet(f.settingKey()),
                            settings.masked(f.settingKey()).orElse(null)))
                    .toList();
            boolean available = creds.stream().allMatch(CredentialStatus::configured);
            list.add(new SourceSettings(s.getCode(), s.getName(), s.getDescription(), s.isRequiresKey(), s.isEnabled(),
                    available, creds, usage(s.getCode())));
        }
        return list;
    }
}
