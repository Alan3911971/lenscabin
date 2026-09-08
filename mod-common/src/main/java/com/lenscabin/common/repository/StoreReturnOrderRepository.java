package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreReturnOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface StoreReturnOrderRepository extends JpaRepository<StoreReturnOrder, Long> {
    List<StoreReturnOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<StoreReturnOrder> findByReturnNo(String returnNo);
    List<StoreReturnOrder> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    List<StoreReturnOrder> findByStoreIdAndReturnTypeOrderByCreatedAtDesc(Long storeId, String returnType);
    List<StoreReturnOrder> findByStoreIdAndOrderIdOrderByCreatedAtDesc(Long storeId, Long orderId);
    long countByStoreIdAndReturnNoStartingWith(Long storeId, String prefix);
}
