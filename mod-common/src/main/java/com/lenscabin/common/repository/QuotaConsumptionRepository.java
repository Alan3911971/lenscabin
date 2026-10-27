package com.lenscabin.common.repository;

import com.lenscabin.common.entity.QuotaConsumption;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;

public interface QuotaConsumptionRepository extends JpaRepository<QuotaConsumption, Long> {
    List<QuotaConsumption> findByStoreIdOrderByCreatedAtDesc(Long storeId);

    List<QuotaConsumption> findByStoreIdAndQuotaTypeOrderByCreatedAtDesc(Long storeId, String quotaType);

    List<QuotaConsumption> findByFactoryIdAndQuotaTypeOrderByCreatedAtDesc(Long factoryId, String quotaType);

    long countByStoreIdAndQuotaType(Long storeId, String quotaType);

    List<QuotaConsumption> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);

    List<QuotaConsumption> findByFactoryIdAndQuotaTypeAndCreatedAtBetweenOrderByCreatedAtAsc(
            Long factoryId, String quotaType, java.time.LocalDateTime start, java.time.LocalDateTime end);

    /** 账本自证用：门店某维度的累计消耗（MODEL 取 model_tokens，TRYON 取 tryon_count） */
    @Query("SELECT COALESCE(SUM(c.modelTokens), 0) FROM QuotaConsumption c " +
           "WHERE c.storeId = :storeId AND c.quotaType = 'MODEL'")
    Long sumModelTokensByStore(@Param("storeId") Long storeId);

    @Query("SELECT COALESCE(SUM(c.tryonCount), 0) FROM QuotaConsumption c " +
           "WHERE c.storeId = :storeId AND c.quotaType = 'TRYON'")
    Long sumTryonCountByStore(@Param("storeId") Long storeId);
}