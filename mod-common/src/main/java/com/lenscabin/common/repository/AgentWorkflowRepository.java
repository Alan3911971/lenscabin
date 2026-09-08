package com.lenscabin.common.repository;
import com.lenscabin.common.entity.AgentWorkflow;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
public interface AgentWorkflowRepository extends JpaRepository<AgentWorkflow, Long> {
    List<AgentWorkflow> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<AgentWorkflow> findByStoreIdAndStatus(Long storeId, String status);
}