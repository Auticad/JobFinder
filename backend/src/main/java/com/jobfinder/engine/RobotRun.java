package com.jobfinder.engine;

import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

@Entity
@Table(name = "robot_runs")
public class RobotRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "robot_id", nullable = false)
    private Long robotId;

    @Enumerated(EnumType.STRING)
    @Column(name = "trigger_type", nullable = false)
    private RunTrigger trigger;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RunStatus status = RunStatus.RUNNING;

    @Column(name = "started_at", nullable = false)
    private LocalDateTime startedAt = LocalDateTime.now();

    @Column(name = "finished_at")
    private LocalDateTime finishedAt;

    @Column(name = "ads_found", nullable = false)
    private int adsFound;

    @Column(name = "ads_new", nullable = false)
    private int adsNew;

    @Column(length = 1000)
    private String message;

    @OneToMany(mappedBy = "run", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private List<RobotRunSource> sources = new ArrayList<>();

    protected RobotRun() {}

    public RobotRun(Long robotId, RunTrigger trigger) {
        this.robotId = robotId;
        this.trigger = trigger;
    }

    public void addSource(RobotRunSource s) {
        s.setRun(this);
        sources.add(s);
    }

    public void finish(RunStatus status, int adsFound, int adsNew, String message) {
        this.status = status;
        this.adsFound = adsFound;
        this.adsNew = adsNew;
        this.message = message == null ? null : message.substring(0, Math.min(1000, message.length()));
        this.finishedAt = LocalDateTime.now();
    }

    public Long getId() { return id; }
    public Long getRobotId() { return robotId; }
    public RunTrigger getTrigger() { return trigger; }
    public RunStatus getStatus() { return status; }
    public LocalDateTime getStartedAt() { return startedAt; }
    public LocalDateTime getFinishedAt() { return finishedAt; }
    public int getAdsFound() { return adsFound; }
    public int getAdsNew() { return adsNew; }
    public String getMessage() { return message; }
    public List<RobotRunSource> getSources() { return sources; }
}
