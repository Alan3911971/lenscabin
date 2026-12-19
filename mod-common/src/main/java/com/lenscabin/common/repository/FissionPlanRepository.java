package com.lenscabin.common.repository;
import com.lenscabin.common.entity.FissionPlan;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
public interface FissionPlanRepository extends JpaRepository<FissionPlan, Long> {
    List<FissionPlan> findByStoreIdAndStatus(Long storeId, String status);
    List<FissionPlan> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<FissionPlan> findFirstByOrderByIdAsc();
}
