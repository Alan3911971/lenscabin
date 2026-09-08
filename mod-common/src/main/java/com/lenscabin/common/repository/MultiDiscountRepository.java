package com.lenscabin.common.repository;

import com.lenscabin.common.entity.MultiDiscount;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface MultiDiscountRepository extends JpaRepository<MultiDiscount, Long> {
    List<MultiDiscount> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
