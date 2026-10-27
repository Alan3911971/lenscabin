package com.lenscabin.common.repository;

import com.lenscabin.common.entity.QuotaTopup;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

/**
 * 额度充值台账（入账凭证）仓储
 *
 * 对账恒等式（写任何 加余额 的代码都必须满足）：
 *   lc_store_quota_model.balance
 *     = SUM(topup.amount WHERE status='EFFECTIVE')
 *     - SUM(consumption.model_tokens)      -- TRYON 维度则为 tryon_count
 */
public interface QuotaTopupRepository extends JpaRepository<QuotaTopup, Long> {

    List<QuotaTopup> findByStoreIdOrderByIdDesc(Long storeId);

    List<QuotaTopup> findByStoreIdAndQuotaTypeOrderByIdDesc(Long storeId, String quotaType);

    /**
     * 支付单号幂等：同一笔微信支付只能产生一条生效台账。
     * payment_ref 列上有唯一索引兜底，这里是业务层的显式拦截。
     * 注意：历史/调整类台账 payment_ref 为 NULL，不会命中本查询。
     */
    List<QuotaTopup> findByPaymentRef(String paymentRef);

    @Query("SELECT COALESCE(SUM(t.amount), 0) FROM QuotaTopup t " +
           "WHERE t.storeId = :storeId AND t.quotaType = :quotaType AND t.status = 'EFFECTIVE'")
    Long sumEffectiveByStore(@Param("storeId") Long storeId, @Param("quotaType") String quotaType);

    @Query("SELECT COALESCE(SUM(t.amount), 0) FROM QuotaTopup t " +
           "WHERE t.factoryId = :factoryId AND t.quotaType = :quotaType AND t.status = 'EFFECTIVE'")
    Long sumEffectiveByFactory(@Param("factoryId") Long factoryId, @Param("quotaType") String quotaType);
}
