package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PickupReceipt;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PickupReceiptRepository extends JpaRepository<PickupReceipt, Long> {
    Optional<PickupReceipt> findByOrderId(Long orderId);
    boolean existsByOrderId(Long orderId);
    List<PickupReceipt> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
