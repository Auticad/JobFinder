package com.jobfinder.geo;

import jakarta.persistence.*;

@Entity
@Table(name = "provinces")
public class Province {
    @Id
    private Integer id;
    @Column(name = "region_id", nullable = false)
    private Integer regionId;
    @Column(nullable = false)
    private String code;
    @Column(nullable = false)
    private String name;

    public Integer getId() { return id; }
    public Integer getRegionId() { return regionId; }
    public String getCode() { return code; }
    public String getName() { return name; }
}
