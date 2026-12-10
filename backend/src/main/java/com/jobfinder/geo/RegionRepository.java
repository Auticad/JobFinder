package com.jobfinder.geo;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface RegionRepository extends JpaRepository<Region, Integer> {
    List<Region> findByCountryCodeOrderByNameAsc(String countryCode);
}
