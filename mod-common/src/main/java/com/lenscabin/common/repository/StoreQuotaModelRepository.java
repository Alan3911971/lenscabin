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

    /**
     * 原子扣额度：影响 0 行表示余额不足，调用方必须拒绝业务。
     * 禁止再写「先查余额再 save」的非原子扣款（并发下会透支）。
     */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaModel m SET m.balance = m.balance - :amt, " +
           "m.totalConsumed = COALESCE(m.totalConsumed, 0) + :amt " +
           "WHERE m.storeId = :storeId AND m.balance >= :amt")
    int deductBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Long amt);

    /** 原子退还额度（预估多扣了、任务失败等场景） */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaModel m SET m.balance = COALESCE(m.balance, 0) + :amt, " +
           "m.totalConsumed = m.totalConsumed - :amt " +
           "WHERE m.storeId = :storeId AND m.totalConsumed >= :amt")
    int refundBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Long amt);

    /**
     * 原生 SQL 读余额：addBalanceAtomic 是 JPQL 批量更新，会绕过一级缓存，
     * 此时用 findByStoreId() 可能拿到更新前的旧实体，必须走原生查询重新落库读取。
     */
    @Query(value = "SELECT COALESCE(balance, 0) FROM lc_store_quota_model WHERE store_id = :storeId",
           nativeQuery = true)
    Long readBalance(@Param("storeId") Long storeId);
}
