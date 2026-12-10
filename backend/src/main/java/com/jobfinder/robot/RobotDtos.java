package com.jobfinder.robot;

import com.jobfinder.engine.RunDtos.RunSummary;
import com.jobfinder.geo.GeoDtos.CountryDto;
import com.jobfinder.geo.GeoDtos.ProvinceDto;
import com.jobfinder.geo.GeoDtos.RegionDto;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;

import java.time.LocalDateTime;
import java.util.List;

public final class RobotDtos {
    private RobotDtos() {}

    public record SiteRequest(
            Long id,
            @NotBlank(message = "L'URL del sito è obbligatorio")
            @Size(max = 1000, message = "URL troppo lungo") String url,
            @Size(max = 100, message = "L'etichetta del sito può avere al massimo 100 caratteri") String label,
            Boolean enabled) {}

    public record RobotRequest(
            @NotBlank(message = "Il nome del robot è obbligatorio")
            @Size(max = 100, message = "Il nome può avere al massimo 100 caratteri") String name,
            @NotBlank(message = "Le parole chiave sono obbligatorie")
            @Size(max = 255, message = "Le parole chiave possono avere al massimo 255 caratteri") String keywords,
            @Size(max = 255, message = "Le parole escluse possono avere al massimo 255 caratteri") String excludedKeywords,
            String countryCode,
            Integer regionId,
            Integer provinceId,
            @NotNull(message = "Indica se cercare anche lavori da remoto") RemoteOption remoteOption,
            ContractType contractType,
            ExperienceLevel experienceLevel,
            @PositiveOrZero(message = "Lo stipendio minimo non può essere negativo")
            @Max(value = 1_000_000, message = "Stipendio minimo non valido") Integer minSalary,
            @NotNull(message = "La frequenza è obbligatoria") RunFrequency frequency,
            Boolean active,
            List<String> sources,
            @Size(max = 50, message = "Puoi inserire al massimo 50 siti") List<@Valid SiteRequest> sites) {}

    public record StatusRequest(@NotNull(message = "Stato obbligatorio") Boolean active) {}

    public record SiteResponse(Long id, String url, String label, boolean enabled,
                               SiteStatus lastStatus, LocalDateTime lastCheckedAt, String lastError) {
        static SiteResponse from(RobotSite s) {
            return new SiteResponse(s.getId(), s.getUrl(), s.getLabel(), s.isEnabled(),
                    s.getLastStatus(), s.getLastCheckedAt(), s.getLastError());
        }
    }

    public record RobotResponse(
            Long id, String name, String keywords, String excludedKeywords,
            CountryDto country, RegionDto region, ProvinceDto province,
            RemoteOption remoteOption, ContractType contractType, ExperienceLevel experienceLevel,
            Integer minSalary, RunFrequency frequency, boolean active,
            List<String> sources, List<SiteResponse> sites,
            LocalDateTime lastRunAt, LocalDateTime createdAt, LocalDateTime updatedAt,
            long adsCount, RunSummary lastRun) {

        static RobotResponse from(SearchRobot r) {
            return from(r, 0, null);
        }

        static RobotResponse from(SearchRobot r, long adsCount, RunSummary lastRun) {
            return new RobotResponse(
                    r.getId(), r.getName(), r.getKeywords(), r.getExcludedKeywords(),
                    CountryDto.from(r.getCountry()), RegionDto.from(r.getRegion()), ProvinceDto.from(r.getProvince()),
                    r.getRemoteOption(), r.getContractType(), r.getExperienceLevel(),
                    r.getMinSalary(), r.getFrequency(), r.isActive(),
                    r.getSources().stream().map(s -> s.getCode()).sorted().toList(),
                    r.getSites().stream().map(SiteResponse::from).toList(),
                    r.getLastRunAt(), r.getCreatedAt(), r.getUpdatedAt(), adsCount, lastRun);
        }
    }
}
