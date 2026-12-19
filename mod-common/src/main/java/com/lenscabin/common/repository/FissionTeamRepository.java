package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionTeam;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FissionTeamRepository extends JpaRepository<FissionTeam, Long> {
    List<FissionTeam> findByPlanIdAndStatusOrderByCreatedAtDesc(Long planId, String status);
    List<FissionTeam> findByLeaderIdOrderByCreatedAtDesc(Long leaderId);
    List<FissionTeam> findByStatus(String status);
    List<FissionTeam> findByPlanIdAndStatus(Long planId, String status);
}
