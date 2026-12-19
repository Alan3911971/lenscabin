package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiPublishTask;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AiPublishTaskRepository extends JpaRepository<AiPublishTask, Long> {
    List<AiPublishTask> findByTaskIdOrderByIdAsc(String taskId);
    List<AiPublishTask> findByTaskIdAndStoreIdOrderByIdAsc(String taskId, Long storeId);
    List<AiPublishTask> findByStatusOrderByIdAsc(String status);
    /** 分发页台账：按门店查全部发布记录，最新在前 */
    List<AiPublishTask> findByStoreIdOrderByIdDesc(Long storeId);
}
