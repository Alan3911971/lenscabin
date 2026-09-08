package com.lenscabin.common.repository;

import com.lenscabin.common.entity.Review;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface ReviewRepository extends JpaRepository<Review, Long> {
    List<Review> findByProductIdAndStatusOrderByCreatedAtDesc(Long productId, String status);
    List<Review> findByUserIdOrderByCreatedAtDesc(Long userId);
    long countByProductIdAndStatus(Long productId, String status);
    List<Review> findAllByOrderByCreatedAtDesc();
    List<Review> findBySiteIdAndStatusOrderByCreatedAtDesc(Long siteId, String status);
    List<Review> findBySiteIdOrderByCreatedAtDesc(Long siteId);
}
