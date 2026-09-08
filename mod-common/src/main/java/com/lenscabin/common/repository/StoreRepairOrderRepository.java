package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreRepairOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreRepairOrderRepository extends JpaRepository<StoreRepairOrder, Long> {
    List<StoreRepairOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<StoreRepairOrder> findByRepairNo(String repairNo);
    List<StoreRepairOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<StoreRepairOrder> findByStoreIdAndRepairTypeOrderByCreatedAtDesc(Long storeId, String repairType);
    List<StoreRepairOrder> findByStoreIdAndConsumerPhoneOrderByCreatedAtDesc(Long storeId, String phone);
    long countByStoreIdAndRepairNoStartingWith(Long storeId, String prefix);
}
