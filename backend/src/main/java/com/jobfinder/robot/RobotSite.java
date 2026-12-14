package com.jobfinder.robot;

import jakarta.persistence.*;

import java.time.LocalDateTime;

@Entity
@Table(name = "robot_sites")
public class RobotSite {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "robot_id")
    private SearchRobot robot;

    @Column(nullable = false, length = 1000)
    private String url;

    @Column(length = 100)
    private String label;

    @Column(nullable = false)
    private boolean enabled = true;

    @Enumerated(EnumType.STRING)
    @Column(name = "last_status")
    private SiteStatus lastStatus;

    @Column(name = "last_checked_at")
    private LocalDateTime lastCheckedAt;

    @Column(name = "last_error")
    private String lastError;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    /** Azzera lo stato di lettura (es. quando cambia l'URL). */
    public void resetStatus() {
        lastStatus = null;
        lastCheckedAt = null;
        lastError = null;
    }

    public Long getId() { return id; }
    public SearchRobot getRobot() { return robot; }
    void setRobot(SearchRobot robot) { this.robot = robot; }
    public String getUrl() { return url; }
    public void setUrl(String url) { this.url = url; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public boolean isEnabled() { return enabled; }
    public void setEnabled(boolean enabled) { this.enabled = enabled; }
    public SiteStatus getLastStatus() { return lastStatus; }
    public LocalDateTime getLastCheckedAt() { return lastCheckedAt; }
    public String getLastError() { return lastError; }
}
