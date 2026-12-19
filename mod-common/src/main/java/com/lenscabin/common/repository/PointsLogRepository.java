package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PointsLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PointsLogRepository extends JpaRepository<PointsLog, Long> {
    Page<PointsLog> findByMemberIdOrderByCreatedAtDesc(Long memberId, Pageable pageable);
    long countByMemberId(Long memberId);
    /** 2026-11-17：每日签到幂等判定 —— 该会员在某个时间点之后的指定类型流水 */
    java.util.List<PointsLog> findByMemberIdAndChangeTypeAndCreatedAtAfter(Long memberId, String changeType, java.time.LocalDateTime after);
}
