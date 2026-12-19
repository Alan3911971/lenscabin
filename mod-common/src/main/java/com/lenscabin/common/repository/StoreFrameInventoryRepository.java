package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreFrameInventory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreFrameInventoryRepository extends JpaRepository<StoreFrameInventory, Long> {
    List<StoreFrameInventory> findByStoreId(Long storeId);
    Optional<StoreFrameInventory> findByStoreIdAndFrameId(Long storeId, Long frameId);
    List<StoreFrameInventory> findByStoreIdIn(List<Long> storeIds);
}
