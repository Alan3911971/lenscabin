package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SkillCombinationLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface SkillCombinationLogRepository extends JpaRepository<SkillCombinationLog, Long> {
    List<SkillCombinationLog> findByCombinationIdOrderByCreatedAtDesc(String combinationId);
    List<SkillCombinationLog> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<SkillCombinationLog> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}
