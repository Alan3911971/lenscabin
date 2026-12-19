package com.lenscabin.ai.repository;

import com.lenscabin.ai.entity.AiBatchGoodsDraft;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface AiBatchGoodsDraftRepository extends JpaRepository<AiBatchGoodsDraft, Long> {
    List<AiBatchGoodsDraft> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<AiBatchGoodsDraft> findByStoreIdAndDraftStatusOrderByCreatedAtDesc(Long storeId, String draftStatus);
}
