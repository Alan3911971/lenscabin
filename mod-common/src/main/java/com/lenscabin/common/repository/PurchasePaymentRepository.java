package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PurchasePayment;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface PurchasePaymentRepository extends JpaRepository<PurchasePayment, Long> {
    List<PurchasePayment> findByPurchaseOrderIdOrderByCreatedAtDesc(Long purchaseOrderId);
    List<PurchasePayment> findByStoreIdOrderByCreatedAtDesc(Long storeId);
}
