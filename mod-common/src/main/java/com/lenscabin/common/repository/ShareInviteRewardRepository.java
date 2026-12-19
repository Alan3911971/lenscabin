package com.lenscabin.common.repository;

import com.lenscabin.common.entity.ShareInviteReward;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * 分享拉新奖励台账仓库（2026-11-17）。
 *
 * <p>{@code findByInviterIdAndInviteeId} 是发放幂等的第一道检查；
 * 真正的硬闸门是表上的 {@code uk_inviter_invitee} 唯一键。</p>
 */
public interface ShareInviteRewardRepository extends JpaRepository<ShareInviteReward, Long> {

    Optional<ShareInviteReward> findByInviterIdAndInviteeId(Long inviterId, Long inviteeId);

    List<ShareInviteReward> findByInviterIdOrderByCreatedAtDesc(Long inviterId);

    long countByInviterId(Long inviterId);

    /** 被邀请人是否已经为别人（或自己）贡献过一次奖励 —— 用于「一人只能帮一人拿券」判定 */
    boolean existsByInviteeId(Long inviteeId);
}
