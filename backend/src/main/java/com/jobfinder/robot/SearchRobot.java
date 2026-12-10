package com.jobfinder.robot;

import com.jobfinder.geo.Country;
import com.jobfinder.geo.Province;
import com.jobfinder.geo.Region;
import com.jobfinder.source.JobSource;
import com.jobfinder.user.User;
import jakarta.persistence.*;

import java.time.LocalDateTime;
import java.util.LinkedHashSet;
import java.util.Set;

@Entity
@Table(name = "search_robots")
public class SearchRobot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id")
    private User user;

    @Column(nullable = false, length = 100)
    private String name;

    @Column(nullable = false)
    private String keywords;

    @Column(name = "excluded_keywords")
    private String excludedKeywords;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "country_code")
    private Country country;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "region_id")
    private Region region;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "province_id")
    private Province province;

    @Enumerated(EnumType.STRING)
    @Column(name = "remote_option", nullable = false)
    private RemoteOption remoteOption = RemoteOption.ANY;

    @Enumerated(EnumType.STRING)
    @Column(name = "contract_type")
    private ContractType contractType;

    @Enumerated(EnumType.STRING)
    @Column(name = "experience_level")
    private ExperienceLevel experienceLevel;

    @Column(name = "min_salary")
    private Integer minSalary;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false)
    private RunFrequency frequency = RunFrequency.DAILY;

    @Column(nullable = false)
    private boolean active = true;

    @Column(name = "last_run_at")
    private LocalDateTime lastRunAt;

    @Column(name = "created_at", nullable = false, updatable = false)
    private LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "updated_at", nullable = false)
    private LocalDateTime updatedAt = LocalDateTime.now();

    @ManyToMany
    @JoinTable(name = "robot_sources",
            joinColumns = @JoinColumn(name = "robot_id"),
            inverseJoinColumns = @JoinColumn(name = "source_code"))
    private Set<JobSource> sources = new LinkedHashSet<>();

    @OneToMany(mappedBy = "robot", cascade = CascadeType.ALL, orphanRemoval = true)
    @OrderBy("id ASC")
    private Set<RobotSite> sites = new LinkedHashSet<>();

    @PreUpdate
    void touch() { updatedAt = LocalDateTime.now(); }

    public void addSite(RobotSite site) {
        site.setRobot(this);
        sites.add(site);
    }

    public Long getId() { return id; }
    public User getUser() { return user; }
    public void setUser(User user) { this.user = user; }
    public String getName() { return name; }
    public void setName(String name) { this.name = name; }
    public String getKeywords() { return keywords; }
    public void setKeywords(String keywords) { this.keywords = keywords; }
    public String getExcludedKeywords() { return excludedKeywords; }
    public void setExcludedKeywords(String excludedKeywords) { this.excludedKeywords = excludedKeywords; }
    public Country getCountry() { return country; }
    public void setCountry(Country country) { this.country = country; }
    public Region getRegion() { return region; }
    public void setRegion(Region region) { this.region = region; }
    public Province getProvince() { return province; }
    public void setProvince(Province province) { this.province = province; }
    public RemoteOption getRemoteOption() { return remoteOption; }
    public void setRemoteOption(RemoteOption remoteOption) { this.remoteOption = remoteOption; }
    public ContractType getContractType() { return contractType; }
    public void setContractType(ContractType contractType) { this.contractType = contractType; }
    public ExperienceLevel getExperienceLevel() { return experienceLevel; }
    public void setExperienceLevel(ExperienceLevel experienceLevel) { this.experienceLevel = experienceLevel; }
    public Integer getMinSalary() { return minSalary; }
    public void setMinSalary(Integer minSalary) { this.minSalary = minSalary; }
    public RunFrequency getFrequency() { return frequency; }
    public void setFrequency(RunFrequency frequency) { this.frequency = frequency; }
    public boolean isActive() { return active; }
    public void setActive(boolean active) { this.active = active; }
    public LocalDateTime getLastRunAt() { return lastRunAt; }
    public LocalDateTime getCreatedAt() { return createdAt; }
    public LocalDateTime getUpdatedAt() { return updatedAt; }
    public Set<JobSource> getSources() { return sources; }
    public Set<RobotSite> getSites() { return sites; }
}
