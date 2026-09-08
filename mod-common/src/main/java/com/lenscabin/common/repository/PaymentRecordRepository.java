package com.lenscabin.common.repository;

import com.lenscabin.common.entity.PaymentRecord;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;

public interface PaymentRecordRepository extends JpaRepository<PaymentRecord, Long> {
    Optional<PaymentRecord> findByOutTradeNo(String outTradeNo);
    List<PaymentRecord> findByOrderIdOrderByCreatedAtDesc(Long orderId);
    List<PaymentRecord> findBySiteIdOrderByCreatedAtDesc(Long siteId);
    List<PaymentRecord> findByStatusOrderByCreatedAtDesc(String status);
}
