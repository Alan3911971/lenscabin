package com.lenscabin.common.repository;

import com.lenscabin.common.entity.AiCreditOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * AI 积分购买订单仓库（2026-11-30）
 *
 * <p>入账幂等只靠 {@link #markPaidAtomic}：UNPAID→PAID 原子翻转，
 * 影响 0 行说明已被处理（或订单不存在），调用方不得重复加积分。</p>
 */
public interface AiCreditOrderRepository extends JpaRepository<AiCreditOrder, Long> {

    Optional<AiCreditOrder> findByOrderNo(String orderNo);

    List<AiCreditOrder> findByStoreIdOrderByIdDesc(Long storeId);

    List<AiCreditOrder> findTop50ByOrderByIdDesc();

    @Modifying
    @Transactional
    @Query("UPDATE AiCreditOrder o SET o.status = 'PAID', o.transactionId = :txId, o.paidAt = :paidAt " +
           "WHERE o.orderNo = :orderNo AND o.status = 'UNPAID'")
    int markPaidAtomic(@Param("orderNo") String orderNo,
                       @Param("txId") String txId,
                       @Param("paidAt") LocalDateTime paidAt);
}
