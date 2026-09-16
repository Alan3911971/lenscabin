package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ContentPipeline;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface ContentPipelineRepository extends JpaRepository<ContentPipeline, Long> {
    Optional<ContentPipeline> findByTaskId(String taskId);
    List<ContentPipeline> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<ContentPipeline> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<ContentPipeline> findByStoreIdAndCurrentStepOrderByCreatedAtDesc(Long storeId, Integer currentStep);
}
