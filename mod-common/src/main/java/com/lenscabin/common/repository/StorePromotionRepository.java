package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StorePromotion;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StorePromotionRepository extends JpaRepository<StorePromotion, Long> {
    List<StorePromotion> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StorePromotion> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<StorePromotion> findByStoreIdAndPromoTypeOrderByCreatedAtDesc(Long storeId, String promoType);
}