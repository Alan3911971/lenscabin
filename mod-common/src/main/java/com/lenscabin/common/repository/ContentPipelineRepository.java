package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ContentPipeline;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

public interface ContentPipelineRepository extends JpaRepository<ContentPipeline, Long> {
    Optional<ContentPipeline> findByTaskId(String taskId);
    List<ContentPipeline> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    /** 列表查询请统一用这个：只取未软删的任务 */
    List<ContentPipeline> findByStoreIdAndDeletedOrderByCreatedAtDesc(Long storeId, Integer deleted);
    List<ContentPipeline> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<ContentPipeline> findByStoreIdAndCurrentStepOrderByCreatedAtDesc(Long storeId, Integer currentStep);
    /** 定时发布扫描器专用：状态 PUBLISH_READY 且到点（scheduled_at <= now）后未软删的任务 */
    List<ContentPipeline> findByPublishStatusAndScheduledAtLessThanEqualAndDeleted(String publishStatus, LocalDateTime scheduledAt, Integer deleted);
}
