package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreRepair;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreRepairRepository extends JpaRepository<StoreRepair, Long> {
    List<StoreRepair> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreRepair> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<StoreRepair> findByCustomerPhoneOrderByCreatedAtDesc(String customerPhone);
}