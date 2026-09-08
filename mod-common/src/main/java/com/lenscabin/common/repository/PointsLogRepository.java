package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PointsLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

public interface PointsLogRepository extends JpaRepository<PointsLog, Long> {
    Page<PointsLog> findByMemberIdOrderByCreatedAtDesc(Long memberId, Pageable pageable);
    long countByMemberId(Long memberId);
}
