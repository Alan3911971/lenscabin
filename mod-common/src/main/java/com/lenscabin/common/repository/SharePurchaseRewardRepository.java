package com.lenscabin.common.repository;

import com.lenscabin.common.entity.SharePurchaseReward;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * 分享有礼 —「好友首次购买」奖励（2026-11-17，LC-SHARE-FIRSTBUY-1117）。
 */
public interface SharePurchaseRewardRepository extends JpaRepository<SharePurchaseReward, Long> {

    /** 幂等检查：这对邀请关系是否已经发过首购奖励 */
    Optional<SharePurchaseReward> findByInviterIdAndInviteeId(Long inviterId, Long inviteeId);

    /** 某分享人的首购奖励明细（小程序「分享有礼」页展示用） */
    List<SharePurchaseReward> findByInviterIdOrderByCreatedAtDesc(Long inviterId);
}
