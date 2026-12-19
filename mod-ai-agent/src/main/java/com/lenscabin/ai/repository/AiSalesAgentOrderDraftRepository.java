package com.lenscabin.ai.repository;

import com.lenscabin.ai.entity.AiSalesAgentOrderDraft;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface AiSalesAgentOrderDraftRepository extends JpaRepository<AiSalesAgentOrderDraft, Long> {

    /** 按门店 + 状态查草稿（店长看门店全部、店员看待确认） */
    List<AiSalesAgentOrderDraft> findByStoreIdAndDraftStatusOrderByIdDesc(Long storeId, String draftStatus);

    List<AiSalesAgentOrderDraft> findByStoreIdOrderByIdDesc(Long storeId);

    /** 店员看自己录入的 */
    List<AiSalesAgentOrderDraft> findByStoreIdAndCreatedByOrderByIdDesc(Long storeId, Long createdBy);

    /** 按正式订单反查草稿（支付回调回填用） */
    Optional<AiSalesAgentOrderDraft> findByFormalOrderId(Long formalOrderId);
}
