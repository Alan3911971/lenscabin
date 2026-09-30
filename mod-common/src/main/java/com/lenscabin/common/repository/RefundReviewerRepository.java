package com.lenscabin.common.repository;

import com.lenscabin.common.entity.RefundReviewer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RefundReviewerRepository extends JpaRepository<RefundReviewer, Long> {
    List<RefundReviewer> findByStoreIdOrderByCreatedAtAsc(Long storeId);
    Optional<RefundReviewer> findByStoreIdAndStaffId(Long storeId, Long staffId);
    void deleteByStoreIdAndStaffId(Long storeId, Long staffId);
}
