package com.jobfinder.engine;

import com.jobfinder.engine.connector.FetchedAd;
import com.jobfinder.engine.connector.JobSourceConnector;
import com.jobfinder.engine.connector.RobotQuery;
import com.jobfinder.engine.connector.RobotQueryConnector;
import com.jobfinder.engine.connector.TextUtils;
import com.jobfinder.engine.site.SiteNotAllowedException;
import com.jobfinder.engine.site.SiteScraper;
import com.jobfinder.notification.NotificationService;
import com.jobfinder.robot.RobotSite;
import com.jobfinder.robot.SearchRobot;
import com.jobfinder.robot.SearchRobotRepository;
import com.jobfinder.source.JobSource;
import com.jobfinder.source.JobSourceRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import java.net.URI;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

/** Esegue un robot: interroga le fonti, filtra gli annunci, li salva e registra l'esito per fonte. */
@Component
public class RobotRunExecutor {

    /** Massimo di annunci salvati per fonte in una singola esecuzione (i più recenti). */
    static final int MAX_ADS_PER_SOURCE = 200;

    private static final Logger log = LoggerFactory.getLogger(RobotRunExecutor.class);

    private record SourcePlan(String code, String name, boolean requiresKey) {}

    private record SitePlan(long id, String url, String label) {}

    private record RobotPlan(long robotId, SearchCriteria criteria, RobotQuery query, List<SourcePlan> sources,
                             List<SitePlan> sites, Set<String> enabledSources) {}

    private final RobotRunRepository runs;
    private final SearchRobotRepository robots;
    private final CriteriaFactory criteriaFactory;
    private final AdStore adStore;
    private final Map<String, JobSourceConnector> connectors;
    private final Map<String, RobotQueryConnector> queryConnectors;
    private final List<SiteScraper> scrapers;
    private final JobSourceRepository jobSources;
    private final TransactionTemplate tx;
    private final NotificationService notifications;

    public RobotRunExecutor(RobotRunRepository runs, SearchRobotRepository robots, CriteriaFactory criteriaFactory,
                            AdStore adStore, List<JobSourceConnector> connectors,
                            List<RobotQueryConnector> queryConnectors, List<SiteScraper> scrapers,
                            JobSourceRepository jobSources, PlatformTransactionManager tm,
                            NotificationService notifications) {
        this.notifications = notifications;
        this.queryConnectors = queryConnectors.stream()
                .collect(Collectors.toMap(RobotQueryConnector::code, Function.identity()));
        this.scrapers = scrapers;
        this.jobSources = jobSources;
        this.runs = runs;
        this.robots = robots;
        this.criteriaFactory = criteriaFactory;
        this.adStore = adStore;
        this.connectors = connectors.stream().collect(Collectors.toMap(JobSourceConnector::code, Function.identity()));
        this.tx = new TransactionTemplate(tm);
    }

    @Async("robotExecutor")
    public void execute(long runId) {
        try {
            run(runId);
        } catch (Exception e) {
            log.error("Esecuzione {} fallita", runId, e);
            tx.executeWithoutResult(s -> runs.findById(runId).ifPresent(r -> {
                r.finish(RunStatus.FAILED, 0, 0, "Errore imprevisto: " + e.getMessage());
                runs.save(r);
                adStore.touchRobotLastRun(r.getRobotId());
            }));
        }
        notifications.afterRun(runId); // annunci nuovi, robot che fallisce di continuo
    }

    private void run(long runId) {
        RobotRun run = runs.findById(runId).orElseThrow();
        RobotPlan plan = tx.execute(s -> buildPlan(run.getRobotId()));

        List<RobotRunSource> results = new ArrayList<>();
        int found = 0, fresh = 0;

        for (SourcePlan src : plan.sources()) {
            long start = System.currentTimeMillis();
            if (!plan.enabledSources().contains(src.code())) {
                results.add(new RobotRunSource(src.code(), SourceRunStatus.SKIPPED, 0, 0, 0, 0, "Fonte spenta"));
                continue;
            }
            JobSourceConnector connector = connectors.get(src.code());
            RobotQueryConnector queryConnector = queryConnectors.get(src.code());
            if (queryConnector != null) {
                String skip = queryConnector.skipReason(plan.query());
                if (skip != null) {
                    results.add(new RobotRunSource(src.code(), SourceRunStatus.SKIPPED, 0, 0, 0, 0, skip));
                    continue;
                }
            }
            if (connector == null && queryConnector == null) {
                String why = src.requiresKey()
                        ? "Connettore non disponibile (serve la chiave API nelle Impostazioni)"
                        : "Connettore non ancora disponibile";
                results.add(new RobotRunSource(src.code(), SourceRunStatus.SKIPPED, 0, 0, 0, 0, why));
                continue;
            }
            try {
                List<FetchedAd> all = connector != null ? connector.fetch() : queryConnector.search(plan.query());
                int[] stored = store(plan, runId, src.code(), all);
                found += stored[0];
                fresh += stored[1];
                results.add(new RobotRunSource(src.code(), SourceRunStatus.SUCCESS, all.size(), stored[0], stored[1],
                        System.currentTimeMillis() - start, null));
            } catch (Exception e) {
                log.warn("Robot {} - fonte {} in errore: {}", plan.robotId(), src.code(), e.getMessage());
                results.add(new RobotRunSource(src.code(), SourceRunStatus.FAILED, 0, 0, 0,
                        System.currentTimeMillis() - start, e.getMessage()));
            }
        }

        for (SitePlan site : plan.sites()) {
            long start = System.currentTimeMillis();
            String name = site.label() != null && !site.label().isBlank() ? site.label() : site.url();
            SiteScraper scraper = scraperFor(site.url());
            if (scraper == null) {
                results.add(new RobotRunSource("SITES", SourceRunStatus.SKIPPED, 0, 0, 0, 0,
                        name + ": indirizzo non valido"));
                continue;
            }
            if (!plan.enabledSources().contains(scraper.sourceCode())) {
                results.add(new RobotRunSource("SITES", SourceRunStatus.SKIPPED, 0, 0, 0, 0,
                        name + ": la fonte " + scraper.sourceCode() + " è spenta"));
                continue;
            }
            try {
                List<FetchedAd> all = scraper.fetch(site.url());
                int[] stored = store(plan, runId, scraper.sourceCode(), all);
                found += stored[0];
                fresh += stored[1];
                results.add(new RobotRunSource("SITES", SourceRunStatus.SUCCESS, all.size(), stored[0], stored[1],
                        System.currentTimeMillis() - start, name));
                adStore.markSite(site.id(), true, null);
            } catch (SiteNotAllowedException e) {
                results.add(new RobotRunSource("SITES", SourceRunStatus.SKIPPED, 0, 0, 0,
                        System.currentTimeMillis() - start, TextUtils.truncate(name + ": " + e.getMessage(), 500)));
                adStore.markSite(site.id(), false, TextUtils.truncate(e.getMessage(), 500));
            } catch (Exception e) {
                log.warn("Robot {} - sito {} in errore: {}", plan.robotId(), site.url(), e.getMessage());
                results.add(new RobotRunSource("SITES", SourceRunStatus.FAILED, 0, 0, 0,
                        System.currentTimeMillis() - start, TextUtils.truncate(name + ": " + e.getMessage(), 500)));
                adStore.markSite(site.id(), false, TextUtils.truncate(e.getMessage(), 500));
            }
        }

        long ok = results.stream().filter(r -> r.getStatus() == SourceRunStatus.SUCCESS).count();
        long failed = results.stream().filter(r -> r.getStatus() == SourceRunStatus.FAILED).count();
        RunStatus status;
        String message;
        if (ok == 0 && failed == 0) {
            status = RunStatus.SKIPPED;
            message = "Nessuna fonte eseguibile al momento";
        } else if (failed == 0) {
            status = RunStatus.SUCCESS;
            message = null;
        } else if (ok > 0) {
            status = RunStatus.PARTIAL;
            message = failed + " fonti in errore";
        } else {
            status = RunStatus.FAILED;
            message = "Tutte le fonti sono in errore";
        }

        final int adsFound = found, adsNew = fresh;
        tx.executeWithoutResult(s -> {
            RobotRun r = runs.findById(runId).orElseThrow();
            results.forEach(r::addSource);
            r.finish(status, adsFound, adsNew, message);
            runs.save(r);
            adStore.touchRobotLastRun(plan.robotId());
        });
        log.info("Robot {} - esecuzione {} terminata: {} ({} trovati, {} nuovi)", plan.robotId(), runId, status, adsFound, adsNew);
    }

    /** Filtra con i criteri del robot, salva i più recenti e restituisce {trovati, nuovi}. */
    private int[] store(RobotPlan plan, long runId, String sourceCode, List<FetchedAd> all) {
        List<FetchedAd> matched = all.stream()
                .filter(ad -> AdMatcher.matches(plan.criteria(), ad))
                .sorted(Comparator.comparing(FetchedAd::publishedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(MAX_ADS_PER_SOURCE)
                .toList();
        int newAds = 0;
        for (FetchedAd ad : matched) {
            long adId = adStore.upsert(sourceCode, ad);
            if (adStore.linkToRobot(plan.robotId(), adId, runId)) newAds++;
        }
        return new int[]{matched.size(), newAds};
    }

    private SiteScraper scraperFor(String url) {
        try {
            URI uri = URI.create(url.trim());
            return scrapers.stream().filter(s -> s.supports(uri)).findFirst().orElse(null);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }

    private RobotPlan buildPlan(long robotId) {
        SearchRobot robot = robots.findWithDetailsById(robotId).orElseThrow();
        List<SourcePlan> sources = robot.getSources().stream()
                .sorted(Comparator.comparingInt(JobSource::getSortOrder))
                .map(s -> new SourcePlan(s.getCode(), s.getName(), s.isRequiresKey()))
                .toList();
        List<SitePlan> sites = robot.getSites().stream()
                .filter(RobotSite::isEnabled)
                .map(s -> new SitePlan(s.getId(), s.getUrl(), s.getLabel()))
                .toList();
        RobotQuery query = new RobotQuery(robot.getKeywords(),
                robot.getCountry() != null ? robot.getCountry().getCode() : null,
                robot.getRegion() != null ? robot.getRegion().getName() : null,
                robot.getProvince() != null ? robot.getProvince().getName() : null);
        Set<String> enabled = jobSources.findByEnabledTrueOrderBySortOrderAsc().stream()
                .map(JobSource::getCode).collect(Collectors.toSet());
        return new RobotPlan(robotId, criteriaFactory.build(robot), query, sources, sites, enabled);
    }
}
