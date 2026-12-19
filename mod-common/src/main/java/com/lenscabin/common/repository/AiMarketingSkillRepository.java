package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiMarketingSkill;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AiMarketingSkillRepository extends JpaRepository<AiMarketingSkill, Long> {
    Optional<AiMarketingSkill> findBySkillId(String skillId);
    List<AiMarketingSkill> findByStatus(Integer status);
    List<AiMarketingSkill> findByCategoryAndStatus(String category, Integer status);
    List<AiMarketingSkill> findAllByOrderByCategoryAscPriorityAsc();
}
