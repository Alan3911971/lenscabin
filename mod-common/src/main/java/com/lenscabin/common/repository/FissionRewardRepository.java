package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionReward;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface FissionRewardRepository extends JpaRepository<FissionReward, Long> {
    List<FissionReward> findByPromoterIdOrderByCreatedAtDesc(Long promoterId);
    List<FissionReward> findByPlanIdOrderByCreatedAtDesc(Long planId);
}