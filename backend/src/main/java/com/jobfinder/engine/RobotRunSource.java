package com.jobfinder.engine;

import jakarta.persistence.*;

@Entity
@Table(name = "robot_run_sources")
public class RobotRunSource {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "run_id")
    private RobotRun run;

    @Column(name = "source_code", nullable = false)
    private String sourceCode;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private SourceRunStatus status;

    @Column(nullable = false)
    private int fetched;

    @Column(nullable = false)
    private int matched;

    @Column(name = "new_ads", nullable = false)
    private int newAds;

    @Column(name = "duration_ms", nullable = false)
    private long durationMs;

    @Column(length = 1000)
    private String message;

    protected RobotRunSource() {}

    public RobotRunSource(String sourceCode, SourceRunStatus status, int fetched, int matched, int newAds,
                          long durationMs, String message) {
        this.sourceCode = sourceCode;
        this.status = status;
        this.fetched = fetched;
        this.matched = matched;
        this.newAds = newAds;
        this.durationMs = durationMs;
        this.message = message == null ? null : message.substring(0, Math.min(1000, message.length()));
    }

    void setRun(RobotRun run) { this.run = run; }
    public Long getId() { return id; }
    public String getSourceCode() { return sourceCode; }
    public SourceRunStatus getStatus() { return status; }
    public int getFetched() { return fetched; }
    public int getMatched() { return matched; }
    public int getNewAds() { return newAds; }
    public long getDurationMs() { return durationMs; }
    public String getMessage() { return message; }
}
