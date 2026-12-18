package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreAiCredit;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;

/**
 * AI 积分账户仓库（2026-11-30）
 *
 * <p>所有余额变动一律走这里的原子 UPDATE，影响 0 行即表示余额不足，
 * 调用方必须拒绝业务，绝不允许先查后写。</p>
 */
public interface StoreAiCreditRepository extends JpaRepository<StoreAiCredit, Long> {
    Optional<StoreAiCredit> findByStoreId(Long storeId);

    /** 原子加积分（充值/赠送/退还） */
    @Modifying
    @Transactional
    @Query("UPDATE StoreAiCredit c SET c.balance = COALESCE(c.balance, 0) + :amt, " +
           "c.totalRecharged = COALESCE(c.totalRecharged, 0) + :amt WHERE c.storeId = :storeId")
    int addBalanceAtomic(@Param("storeId") Long storeId, @Param("amt") Integer amt);

    /** 原子扣积分：影响 0 行 = 余额不足或无账户行，调用方必须拦截 */
    @Modifying
    @Transactional
    @Query("UPDATE StoreAiCredit c SET c.balance = c.balance - :amt, " +
           "c.totalConsumed = COALESCE(c.totalConsumed, 0) + :amt " +
           "WHERE c.storeId = :storeId AND c.balance >= :amt")
    int deductCreditsAtomic(@Param("storeId") Long storeId, @Param("amt") Integer amt);

    /** 原子退还积分（任务失败/异常） */
    @Modifying
    @Transactional
    @Query("UPDATE StoreAiCredit c SET c.balance = COALESCE(c.balance, 0) + :amt, " +
           "c.totalConsumed = GREATEST(COALESCE(c.totalConsumed, 0) - :amt, 0) " +
           "WHERE c.storeId = :storeId")
    int refundCreditsAtomic(@Param("storeId") Long storeId, @Param("amt") Integer amt);

    /** 原生 SQL 读余额，避开 JPQL 批量更新绕过一级缓存的问题 */
    @Query(value = "SELECT COALESCE(balance, 0) FROM lc_store_ai_credit WHERE store_id = :storeId",
           nativeQuery = true)
    Integer readBalance(@Param("storeId") Long storeId);
}
