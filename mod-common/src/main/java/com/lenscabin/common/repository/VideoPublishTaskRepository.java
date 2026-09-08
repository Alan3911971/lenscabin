package com.lenscabin.common.repository;

import com.lenscabin.common.entity.VideoPublishTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface VideoPublishTaskRepository extends JpaRepository<VideoPublishTask, Long> {

    List<VideoPublishTask> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    List<VideoPublishTask> findByContentIdOrderByPlatformAsc(Long contentId);

    List<VideoPublishTask> findByStoreIdAndPlatformOrderByCreatedAtDesc(Long storeId, String platform);

    List<VideoPublishTask> findByStatusOrderByCreatedAtAsc(String status);

    List<VideoPublishTask> findByStatusAndScheduledAtBeforeOrderByScheduledAtAsc(String status,
            java.time.LocalDateTime now);
}
