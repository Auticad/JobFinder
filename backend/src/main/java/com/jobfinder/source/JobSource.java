package com.jobfinder.source;

import jakarta.persistence.*;

@Entity
@Table(name = "job_sources")
public class JobSource {
    @Id
    private String code;
    @Column(nullable = false)
    private String name;
    private String description;
    @Column(name = "requires_key", nullable = false)
    private boolean requiresKey;
    @Column(nullable = false)
    private boolean enabled;
    @Column(name = "site_reader", nullable = false)
    private boolean siteReader;
    @Column(name = "sort_order", nullable = false)
    private int sortOrder;

    public String getCode() { return code; }
    public String getName() { return name; }
    public String getDescription() { return description; }
    public boolean isRequiresKey() { return requiresKey; }
    public boolean isEnabled() { return enabled; }
    public boolean isSiteReader() { return siteReader; }
    public int getSortOrder() { return sortOrder; }
}
