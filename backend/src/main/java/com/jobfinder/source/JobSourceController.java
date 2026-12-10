package com.jobfinder.source;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

@RestController
@RequestMapping("/api/sources")
public class JobSourceController {

    public record JobSourceDto(String code, String name, String description, boolean requiresKey, boolean siteReader) {}

    private final JobSourceRepository sources;

    public JobSourceController(JobSourceRepository sources) {
        this.sources = sources;
    }

    @GetMapping
    public List<JobSourceDto> list() {
        return sources.findByEnabledTrueOrderBySortOrderAsc().stream()
                .map(s -> new JobSourceDto(s.getCode(), s.getName(), s.getDescription(), s.isRequiresKey(), s.isSiteReader()))
                .toList();
    }
}
