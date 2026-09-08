package com.lenscabin.common.repository;
import com.lenscabin.common.entity.*;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.*;
public interface PurchaseOrderRepository extends JpaRepository<PurchaseOrder, Long> {
    List<PurchaseOrder> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    Optional<PurchaseOrder> findByOrderNo(String orderNo);
}
