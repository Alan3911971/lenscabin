package com.lenscabin.common.repository;

import com.lenscabin.common.entity.BlindBoxRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface BlindBoxRecordRepository extends JpaRepository<BlindBoxRecord, Long> {
    List<BlindBoxRecord> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<BlindBoxRecord> findByMemberIdOrderByCreatedAtDesc(Long memberId);
    List<BlindBoxRecord> findByOrderId(Long orderId);
    long countByBlindBoxId(Long blindBoxId);
}
