package com.lenscabin.ai.repository;

import com.lenscabin.ai.entity.AiRefundCompensateDraft;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AiRefundCompensateDraftRepository extends JpaRepository<AiRefundCompensateDraft, Long> {
    List<AiRefundCompensateDraft> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<AiRefundCompensateDraft> findByStoreIdAndDraftStatusOrderByCreatedAtDesc(Long storeId, String draftStatus);
}
