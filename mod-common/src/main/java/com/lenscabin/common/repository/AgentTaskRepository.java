package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AgentTask;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface AgentTaskRepository extends JpaRepository<AgentTask, Long> {
    List<AgentTask> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<AgentTask> findByStoreIdAndAgentTypeOrderByCreatedAtDesc(Long storeId, String agentType);
    List<AgentTask> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    long countByStoreIdAndAgentTypeAndStatus(Long storeId, String agentType, String status);
}