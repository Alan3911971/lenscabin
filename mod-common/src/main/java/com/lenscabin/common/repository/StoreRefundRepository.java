package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreRefund;
import org.springframework.data.jpa.repository.JpaRepository;
import java.time.LocalDateTime;
import java.util.List;

public interface StoreRefundRepository extends JpaRepository<StoreRefund, Long> {
    List<StoreRefund> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreRefund> findByStoreIdAndStatusOrderByCreatedAtDesc(Long storeId, String status);
    // ===== PH1-21 数据报表: 退款额(APPROVED/COMPLETED) =====
    List<StoreRefund> findByStoreIdAndCreatedAtBetween(Long storeId, LocalDateTime start, LocalDateTime end);
    // ===== MEMBER-CENTER-DB-003: C端按手机号查售后 =====
    List<StoreRefund> findByCustomerPhoneOrderByCreatedAtDesc(String customerPhone);
}