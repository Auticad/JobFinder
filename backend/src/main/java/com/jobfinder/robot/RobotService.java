package com.jobfinder.robot;

import com.jobfinder.common.ApiException;
import com.jobfinder.engine.RobotRunService;
import com.jobfinder.engine.RunDtos.RunSummary;
import com.jobfinder.geo.*;
import com.jobfinder.robot.RobotDtos.RobotRequest;
import com.jobfinder.robot.RobotDtos.RobotResponse;
import com.jobfinder.robot.RobotDtos.SiteRequest;
import com.jobfinder.source.JobSource;
import com.jobfinder.source.JobSourceRepository;
import com.jobfinder.user.User;
import com.jobfinder.user.UserRepository;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.net.URI;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
@Transactional
public class RobotService {

    private final SearchRobotRepository robots;
    private final UserRepository users;
    private final CountryRepository countries;
    private final RegionRepository regions;
    private final ProvinceRepository provinces;
    private final JobSourceRepository sources;
    private final RobotRunService runService;

    public RobotService(SearchRobotRepository robots, UserRepository users, CountryRepository countries,
                        RegionRepository regions, ProvinceRepository provinces, JobSourceRepository sources,
                        RobotRunService runService) {
        this.runService = runService;
        this.robots = robots;
        this.users = users;
        this.countries = countries;
        this.regions = regions;
        this.provinces = provinces;
        this.sources = sources;
    }

    @Transactional(readOnly = true)
    public List<RobotResponse> list(String username) {
        List<SearchRobot> list = robots.findByUserIdOrderByCreatedAtDesc(user(username).getId());
        List<Long> ids = list.stream().map(SearchRobot::getId).toList();
        Map<Long, Long> counts = runService.adsCount(ids);
        Map<Long, RunSummary> lastRuns = runService.lastRuns(ids);
        return list.stream()
                .map(r -> RobotResponse.from(r, counts.getOrDefault(r.getId(), 0L), lastRuns.get(r.getId())))
                .toList();
    }

    @Transactional(readOnly = true)
    public RobotResponse get(String username, Long id) {
        return enriched(owned(username, id));
    }

    /** Risposta con numero di annunci e ultima esecuzione. */
    private RobotResponse enriched(SearchRobot r) {
        Long id = r.getId();
        return RobotResponse.from(r, runService.adsCount(List.of(id)).getOrDefault(id, 0L),
                runService.lastRuns(List.of(id)).get(id));
    }

    public RobotResponse create(String username, RobotRequest req) {
        SearchRobot robot = new SearchRobot();
        robot.setUser(user(username));
        apply(robot, req);
        return enriched(robots.saveAndFlush(robot));
    }

    public RobotResponse update(String username, Long id, RobotRequest req) {
        SearchRobot robot = owned(username, id);
        apply(robot, req);
        return enriched(robots.saveAndFlush(robot));
    }

    public RobotResponse setActive(String username, Long id, boolean active) {
        SearchRobot robot = owned(username, id);
        robot.setActive(active);
        return enriched(robots.saveAndFlush(robot));
    }

    public RobotResponse duplicate(String username, Long id) {
        SearchRobot src = owned(username, id);
        SearchRobot copy = new SearchRobot();
        copy.setUser(src.getUser());
        String name = src.getName() + " (copia)";
        copy.setName(name.length() > 100 ? name.substring(0, 100) : name);
        copy.setKeywords(src.getKeywords());
        copy.setExcludedKeywords(src.getExcludedKeywords());
        copy.setCountry(src.getCountry());
        copy.setRegion(src.getRegion());
        copy.setProvince(src.getProvince());
        copy.setRemoteOption(src.getRemoteOption());
        copy.setContractType(src.getContractType());
        copy.setExperienceLevel(src.getExperienceLevel());
        copy.setMinSalary(src.getMinSalary());
        copy.setFrequency(src.getFrequency());
        copy.setActive(false); // la copia parte in pausa, così l'utente la può modificare prima
        copy.getSources().addAll(src.getSources());
        for (RobotSite s : src.getSites()) {
            RobotSite site = new RobotSite();
            site.setUrl(s.getUrl());
            site.setLabel(s.getLabel());
            site.setEnabled(s.isEnabled());
            copy.addSite(site);
        }
        return RobotResponse.from(robots.saveAndFlush(copy));
    }

    public void delete(String username, Long id) {
        robots.delete(owned(username, id));
    }

    // ------------------------------------------------------------------

    private void apply(SearchRobot robot, RobotRequest req) {
        robot.setName(req.name().trim());
        robot.setKeywords(req.keywords().trim());
        robot.setExcludedKeywords(blankToNull(req.excludedKeywords()));
        robot.setRemoteOption(req.remoteOption());
        robot.setContractType(req.contractType());
        robot.setExperienceLevel(req.experienceLevel());
        robot.setMinSalary(req.minSalary());
        robot.setFrequency(req.frequency());
        if (req.active() != null) robot.setActive(req.active());
        applyLocation(robot, req);
        applySources(robot, req.sources());
        applySites(robot, req.sites() == null ? List.of() : req.sites());

        boolean hasEnabledSite = robot.getSites().stream().anyMatch(RobotSite::isEnabled);
        if (robot.getSources().isEmpty() && !hasEnabledSite) {
            throw ApiException.badRequest("Seleziona almeno una fonte oppure inserisci almeno un sito da monitorare");
        }
    }

    /** Paese, regione e provincia sono facoltativi ma devono essere coerenti tra loro. */
    private void applyLocation(SearchRobot robot, RobotRequest req) {
        Province province = null;
        Region region = null;
        Country country = null;

        if (req.provinceId() != null) {
            province = provinces.findById(req.provinceId())
                    .orElseThrow(() -> ApiException.badRequest("Provincia non valida"));
            if (req.regionId() != null && !req.regionId().equals(province.getRegionId())) {
                throw ApiException.badRequest("La provincia non appartiene alla regione scelta");
            }
            region = regions.findById(province.getRegionId()).orElseThrow();
        } else if (req.regionId() != null) {
            region = regions.findById(req.regionId())
                    .orElseThrow(() -> ApiException.badRequest("Regione non valida"));
        }

        String countryCode = blankToNull(req.countryCode());
        if (region != null) {
            if (countryCode != null && !countryCode.equalsIgnoreCase(region.getCountryCode())) {
                throw ApiException.badRequest("La regione non appartiene al paese scelto");
            }
            countryCode = region.getCountryCode();
        }
        if (countryCode != null) {
            String code = countryCode.toUpperCase();
            country = countries.findById(code).orElseThrow(() -> ApiException.badRequest("Paese non valido"));
        }

        robot.setCountry(country);
        robot.setRegion(region);
        robot.setProvince(province);
    }

    private void applySources(SearchRobot robot, List<String> codes) {
        // Accetta le fonti attive e quelle già scelte dal robot anche se nel frattempo sono state spente
        Map<String, JobSource> available = new HashMap<>();
        robot.getSources().forEach(s -> available.put(s.getCode(), s));
        sources.findByEnabledTrueOrderBySortOrderAsc().stream().filter(s -> !s.isSiteReader())
                .forEach(s -> available.put(s.getCode(), s));
        robot.getSources().clear();
        if (codes == null || codes.isEmpty()) return;
        for (String code : new LinkedHashSet<>(codes)) {
            JobSource s = available.get(code);
            if (s == null) throw ApiException.badRequest("Fonte non valida: " + code);
            robot.getSources().add(s);
        }
    }

    /** Sincronizza i siti: aggiorna quelli esistenti (per id), aggiunge i nuovi, rimuove quelli tolti. */
    private void applySites(SearchRobot robot, List<SiteRequest> requested) {
        Map<Long, RobotSite> existing = robot.getSites().stream()
                .filter(s -> s.getId() != null)
                .collect(Collectors.toMap(RobotSite::getId, Function.identity()));
        Set<String> seenUrls = new HashSet<>();
        List<RobotSite> keep = new ArrayList<>();

        for (SiteRequest r : requested) {
            String url = normalizeUrl(r.url());
            if (!seenUrls.add(url.toLowerCase())) {
                throw ApiException.badRequest("Il sito " + url + " è inserito più volte");
            }
            RobotSite site = r.id() != null ? existing.get(r.id()) : null;
            if (site == null) {
                site = new RobotSite();
                robot.addSite(site);
            } else if (!url.equals(site.getUrl())) {
                site.resetStatus();
            }
            site.setUrl(url);
            site.setLabel(blankToNull(r.label()));
            site.setEnabled(r.enabled() == null || r.enabled());
            keep.add(site);
        }
        robot.getSites().removeIf(s -> !keep.contains(s));
    }

    private String normalizeUrl(String raw) {
        String url = raw.trim();
        if (!url.matches("(?i)^https?://.*")) url = "https://" + url;
        try {
            URI uri = URI.create(url);
            if (uri.getHost() == null || !uri.getHost().contains(".")) throw new IllegalArgumentException();
        } catch (IllegalArgumentException e) {
            throw ApiException.badRequest("URL non valido: " + raw.trim());
        }
        return url;
    }

    private SearchRobot owned(String username, Long id) {
        return robots.findByIdAndUserId(id, user(username).getId())
                .orElseThrow(() -> ApiException.notFound("Robot non trovato"));
    }

    private User user(String username) {
        return users.findByUsername(username)
                .orElseThrow(() -> new ApiException(HttpStatus.UNAUTHORIZED, "Utente non trovato"));
    }

    private static String blankToNull(String s) {
        return s == null || s.isBlank() ? null : s.trim();
    }
}
