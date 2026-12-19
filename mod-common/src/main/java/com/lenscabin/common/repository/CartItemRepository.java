package com.lenscabin.common.repository;

import com.lenscabin.common.entity.CartItem;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;
import java.util.List;
import java.util.Optional;

@Repository
public interface CartItemRepository extends JpaRepository<CartItem, Long> {
    List<CartItem> findBySiteIdAndUserIdOrderByCreatedAtDesc(Long siteId, Long userId);
    Optional<CartItem> findBySiteIdAndUserIdAndProductId(Long siteId, Long userId, Long productId);
    void deleteBySiteIdAndUserId(Long siteId, Long userId);
    int countBySiteIdAndUserId(Long siteId, Long userId);
}
