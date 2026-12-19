package com.lenscabin.common.repository;

import com.lenscabin.common.entity.StoreQuotaPurchase;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

public interface StoreQuotaPurchaseRepository extends JpaRepository<StoreQuotaPurchase, Long> {
    List<StoreQuotaPurchase> findByStoreIdOrderByCreatedAtDesc(Long storeId);
    List<StoreQuotaPurchase> findByFactoryIdOrderByCreatedAtDesc(Long factoryId);
    List<StoreQuotaPurchase> findByFactoryIdAndPaymentStatusOrderByCreatedAtDesc(Long factoryId, String status);
    List<StoreQuotaPurchase> findByPaymentStatusOrderByCreatedAtDesc(String paymentStatus);
    long countByFactoryIdAndPaymentStatus(Long factoryId, String status);

    /**
     * 按微信支付订单号定位购买记录（remark 格式固定为「微信支付订单号：LCxxx」）
     * 用 SQL 后缀匹配，替代原先 findAll().stream() 的全表扫描
     */
    List<StoreQuotaPurchase> findByRemarkEndingWithOrderByIdDesc(String suffix);

    /**
     * 原子置为已支付：只有「当前不是 PAID」的那一次调用能成功。
     * 返回 0 表示已被处理过（微信重复通知），调用方必须跳过入账，这是幂等的唯一可靠实现。
     */
    @Modifying
    @Transactional
    @Query("UPDATE StoreQuotaPurchase p SET p.paymentStatus = 'PAID', p.confirmedBy = :by, " +
           "p.confirmedAt = :at WHERE p.id = :id AND p.paymentStatus <> 'PAID'")
    int markPaidAtomic(@Param("id") Long id,
                       @Param("by") String confirmedBy,
                       @Param("at") LocalDateTime confirmedAt);
}
