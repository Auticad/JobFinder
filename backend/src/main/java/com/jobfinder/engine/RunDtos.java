package com.jobfinder.engine;

import java.time.LocalDateTime;
import java.util.List;

public final class RunDtos {
    private RunDtos() {}

    public record RunSourceResponse(String sourceCode, SourceRunStatus status, int fetched, int matched, int newAds,
                                    long durationMs, String message) {
        static RunSourceResponse from(RobotRunSource s) {
            return new RunSourceResponse(s.getSourceCode(), s.getStatus(), s.getFetched(), s.getMatched(),
                    s.getNewAds(), s.getDurationMs(), s.getMessage());
        }
    }

    public record RunResponse(Long id, RunTrigger trigger, RunStatus status, LocalDateTime startedAt,
                              LocalDateTime finishedAt, int adsFound, int adsNew, String message,
                              List<RunSourceResponse> sources) {
        public static RunResponse from(RobotRun r) {
            return new RunResponse(r.getId(), r.getTrigger(), r.getStatus(), r.getStartedAt(), r.getFinishedAt(),
                    r.getAdsFound(), r.getAdsNew(), r.getMessage(),
                    r.getSources().stream().map(RunSourceResponse::from).toList());
        }
    }

    /** Riepilogo dell'ultima esecuzione mostrato nella scheda del robot. */
    public record RunSummary(Long id, RunStatus status, LocalDateTime startedAt, LocalDateTime finishedAt, int adsNew) {}

    public record AdResponse(Long id, String sourceCode, String sourceName, String title, String company,
                             String location, String excerpt, boolean remote, String salaryText,
                             String contractText, String url, LocalDateTime publishedAt, LocalDateTime foundAt,
                             boolean isNew) {}
}
