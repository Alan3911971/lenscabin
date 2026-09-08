package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaPurchase;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface StoreQuotaPurchaseRepository extends JpaRepository<StoreQuotaPurchase, Long> {
    List<StoreQuotaPurchase> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreQuotaPurchase> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<StoreQuotaPurchase> findByFactoryIdAndPaymentStatusOrderByCreatedAtDesc(Long factoryId, String status);
    long countByFactoryIdAndPaymentStatus(Long factoryId, String status);
}
