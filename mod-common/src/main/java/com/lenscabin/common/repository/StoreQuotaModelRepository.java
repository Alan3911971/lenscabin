package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaModel;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

public interface StoreQuotaModelRepository extends JpaRepository<StoreQuotaModel, Long> {
    Optional<StoreQuotaModel> findByStoreId(Long storeId);

    /**
     * 原子加额度：数据库侧自增，避免「读-改-写」在并发回调下丢额度/超发。
     * 用 COALESCE 兼容历史行 balance 为 NULL 的情况。
     */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaModel m SET m.balance = COALESCE(m.balance, 0) + :amt, " +
           "m.totalRecharged = COALESCE(m.totalRecharged, 0) + :amt WHERE m.storeId = :storeId")
    int addBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Long amt);
}
