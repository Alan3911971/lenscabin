package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreInventory;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreInventoryRepository extends JpaRepository<StoreInventory, Long> {
    Optional<StoreInventory> findByStoreIdAndSkuTypeAndSkuId(Long storeId, String skuType, Long skuId);
    List<StoreInventory> findByStoreId(Long storeId);
    List<StoreInventory> findByStoreIdAndQuantityLessThanEqual(Long storeId, Integer qty);
}
