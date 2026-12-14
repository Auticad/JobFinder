package com.jobfinder.robot;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface SearchRobotRepository extends JpaRepository<SearchRobot, Long> {

    @EntityGraph(attributePaths = {"country", "region", "province", "sources", "sites"})
    List<SearchRobot> findByUserIdOrderByCreatedAtDesc(Long userId);

    @EntityGraph(attributePaths = {"country", "region", "province", "sources", "sites"})
    Optional<SearchRobot> findByIdAndUserId(Long id, Long userId);

    @EntityGraph(attributePaths = {"country", "region", "province", "sources", "sites"})
    Optional<SearchRobot> findWithDetailsById(Long id);

    boolean existsByIdAndUserId(Long id, Long userId);
}
