package com.jobfinder.geo;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ProvinceRepository extends JpaRepository<Province, Integer> {
    List<Province> findByRegionIdOrderByNameAsc(Integer regionId);
}
