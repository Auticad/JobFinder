package com.jobfinder.geo;

import jakarta.persistence.*;

@Entity
@Table(name = "regions")
public class Region {
    @Id
    private Integer id;
    @Column(name = "country_code", nullable = false, length = 2)
    private String countryCode;
    @Column(nullable = false)
    private String name;

    public Integer getId() { return id; }
    public String getCountryCode() { return countryCode; }
    public String getName() { return name; }
}
