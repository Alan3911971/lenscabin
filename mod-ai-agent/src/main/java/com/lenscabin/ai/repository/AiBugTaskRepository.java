package com.lenscabin.ai.repository;

import com.lenscabin.ai.entity.AiBugTask;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AiBugTaskRepository extends JpaRepository<AiBugTask, Long> {
    List<AiBugTask> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<AiBugTask> findByStoreIdAndFixStatusOrderByCreatedAtDesc(Long storeId, String fixStatus);
    List<AiBugTask> findByStoreIdAndPriorityOrderByCreatedAtDesc(Long storeId, String priority);
}
