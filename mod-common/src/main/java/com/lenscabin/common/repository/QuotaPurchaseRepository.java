package com.lenscabin.common.repository;

import com.lenscabin.common.entity.QuotaPurchase;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface QuotaPurchaseRepository extends JpaRepository<QuotaPurchase, Long> {
    List<QuotaPurchase> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);

    List<QuotaPurchase> findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(Long factoryId, String quotaType);

    List<QuotaPurchase> findByQuotaTypeOrderByCreatedAtDesc(String quotaType);

    List<QuotaPurchase> findByPaymentStatusOrderByCreatedAtDesc(String paymentStatus);

    long countByPaymentStatus(String paymentStatus);
}