package com.lenscabin.ai.repository;

import com.lenscabin.ai.entity.AiBatchGoodsItemDraft;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AiBatchGoodsItemDraftRepository extends JpaRepository<AiBatchGoodsItemDraft, Long> {
    List<AiBatchGoodsItemDraft> findByDraftIdOrderByIdAsc(Long draftId);
    List<AiBatchGoodsItemDraft> findByDraftIdAndItemStatusOrderByIdAsc(Long draftId, String itemStatus);
}
