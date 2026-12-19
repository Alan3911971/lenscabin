package com.lenscabin.ai.repository;

import com.lenscabin.ai.entity.AiWarehouseInoutDraft;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AiWarehouseInoutDraftRepository extends JpaRepository<AiWarehouseInoutDraft, Long> {
    List<AiWarehouseInoutDraft> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<AiWarehouseInoutDraft> findByStoreIdAndBizTypeOrderByCreatedAtDesc(Long storeId, String bizType);
    List<AiWarehouseInoutDraft> findByStoreIdAndDraftStatusOrderByCreatedAtDesc(Long storeId, String draftStatus);
}
