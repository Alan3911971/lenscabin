package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreInventoryLog;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreInventoryLogRepository extends JpaRepository<StoreInventoryLog, Long> {
    List<StoreInventoryLog> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreInventoryLog> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
}