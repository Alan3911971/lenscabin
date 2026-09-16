package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SkillCombination;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface SkillCombinationRepository extends JpaRepository<SkillCombination, Long> {
    Optional<SkillCombination> findByCombinationId(String combinationId);
    List<SkillCombination> findByStatus(Integer status);
    List<SkillCombination> findByCategoryAndStatus(String category, Integer status);
    List<SkillCombination> findAllByOrderByCategoryAscIdAsc();
}
