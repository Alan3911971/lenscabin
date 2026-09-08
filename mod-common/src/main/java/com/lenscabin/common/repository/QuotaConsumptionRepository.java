package com.lenscabin.common.repository;

import com.lenscabin.common.entity.QuotaConsumption;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;

public interface QuotaConsumptionRepository extends JpaRepository<QuotaConsumption, Long> {
    List<QuotaConsumption> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    List<QuotaConsumption> findByStoreIdAndQuotaTypeOrderByCreatedAtDesc(Long storeId, String quotaType);

    List<QuotaConsumption> findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(Long factoryId, String quotaType);

    long countByStoreIdAndQuotaType(Long storeId, String quotaType);

    List<QuotaConsumption> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);

    List<QuotaConsumption> findByFactoryIdAndQuotaTypeAndCreatedAtBetweenOrderByCreatedAtAsc(
            Long factoryId, String quotaType, java.time.LocalDateTime start, java.time.LocalDateTime end);
}