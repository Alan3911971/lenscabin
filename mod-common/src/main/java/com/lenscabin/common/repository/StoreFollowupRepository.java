package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreFollowup;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreFollowupRepository extends JpaRepository<StoreFollowup, Long> {
    List<StoreFollowup> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreFollowup> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);

    /** 幂等校验: 同一订单同一类型的回访任务是否已存在 */
    boolean existsByOrderIdAndFollowupType(Long orderId, String followupType);

    /** 会员关联回访(自动生成任务按 memberId 过滤, 手写任务 memberId 为空由手机号兜底) */
    List<StoreFollowup> findByMemberIdOrderByCreatedAtDesc(Long memberId);
}
