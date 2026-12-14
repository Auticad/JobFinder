package com.jobfinder.source;

import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface JobSourceRepository extends JpaRepository<JobSource, String> {
    List<JobSource> findByEnabledTrueOrderBySortOrderAsc();
}
