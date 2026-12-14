package com.jobfinder.engine;

import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

public interface RobotRunRepository extends JpaRepository<RobotRun, Long> {

    @EntityGraph(attributePaths = "sources")
    List<RobotRun> findTop20ByRobotIdOrderByStartedAtDesc(Long robotId);

    @EntityGraph(attributePaths = "sources")
    Optional<RobotRun> findByIdAndRobotId(Long id, Long robotId);

    @Transactional
    @Modifying
    @Query(value = "UPDATE robot_runs SET status = 'FAILED', finished_at = NOW(), "
            + "message = 'Esecuzione interrotta dal riavvio del server' WHERE status = 'RUNNING'", nativeQuery = true)
    int failInterruptedRuns();
}
