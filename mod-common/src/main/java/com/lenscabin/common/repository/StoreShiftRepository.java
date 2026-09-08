package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreShift;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreShiftRepository extends JpaRepository<StoreShift, Long> {
    List<StoreShift> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreShift> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}