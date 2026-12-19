package com.lenscabin.common.repository;

import com.lenscabin.common.entity.RefundAiReview;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface RefundAiReviewRepository extends JpaRepository<RefundAiReview, Long> {
    Optional<RefundAiReview> findByRefundId(Long refundId);
    List<RefundAiReview> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
