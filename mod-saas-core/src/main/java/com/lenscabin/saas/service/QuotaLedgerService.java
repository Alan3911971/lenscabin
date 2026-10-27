package com.lenscabin.saas.service;

import com.lenscabin.common.entity.QuotaTopup;
import com.lenscabin.common.entity.StoreQuotaModel;
import com.lenscabin.common.entity.StoreQuotaTryon;
import com.lenscabin.common.entity.WholesaleQuotaModel;
import com.lenscabin.common.entity.WholesaleQuotaTryon;
import com.lenscabin.common.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 额度入账总闸（唯一加钱入口）
 *
 * 设计红线：
 * 1. 任何「增加门店/工厂额度」的代码都必须走这里，禁止在 Controller 里直接 setBalance。
 * 2. 加余额与写台账（lc_quota_topup）必须在同一事务，任一步失败整体回滚。
 * 3. payment_ref 非空时代表有外部支付单号，同单号只能生效一次（幂等）。
 * 4. 对账恒等式：balance = SUM(topup.amount WHERE status='EFFECTIVE') - SUM(消耗流水)
 *
 * 建账背景（2026-10-27）：此前门店 100 万 token、700 次试戴被各处直接写余额，查不到任何来源；
 * 本服务上线后「没有记账凭证的余额增长」在代码层面不再可能发生。
 */
@Service
public class QuotaLedgerService {

    private static final Logger logger = LoggerFactory.getLogger(QuotaLedgerService.class);

    private final QuotaTopupRepository topupRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final WholesaleQuotaTryonRepository wTryonRepo;

    public QuotaLedgerService(QuotaTopupRepository topupRepo,
                              StoreQuotaModelRepository sModelRepo,
                              StoreQuotaTryonRepository sTryonRepo,
                              WholesaleQuotaModelRepository wModelRepo,
                              WholesaleQuotaTryonRepository wTryonRepo) {
        this.topupRepo = topupRepo;
        this.sModelRepo = sModelRepo;
        this.sTryonRepo = sTryonRepo;
        this.wModelRepo = wModelRepo;
        this.wTryonRepo = wTryonRepo;
    }

    /** 入账结果：applied=false 表示幂等跳过（重复支付通知），余额未变 */
    public static class CreditResult {
        private final boolean applied;
        private final Long topupId;
        private final long balanceAfter;

        public CreditResult(boolean applied, Long topupId, long balanceAfter) {
            this.applied = applied;
            this.topupId = topupId;
            this.balanceAfter = balanceAfter;
        }

        public boolean isApplied() { return applied; }
        public Long getTopupId() { return topupId; }
        public long getBalanceAfter() { return balanceAfter; }
    }

    /**
     * 门店额度入账（TRYON 按次 / MODEL 按 token）
     *
     * @param paymentRef 外部支付单号；无则为 null（如 SaaS 手工调整）
     */
    @Transactional
    public CreditResult creditStore(Long storeId, String quotaType, long amount, String channel,
                                    String paymentRef, BigDecimal unitPrice, BigDecimal totalAmount,
                                    Long factoryId, String operator, String remark) {
        if (storeId == null) {
            throw new IllegalArgumentException("门店ID不能为空");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("入账数量必须为正：" + amount);
        }
        // 幂等：有支付单号时，同一笔支付只允许生效一次
        if (paymentRef != null && !paymentRef.trim().isEmpty()) {
            List<QuotaTopup> exist = topupRepo.findByPaymentRef(paymentRef);
            if (!exist.isEmpty()) {
                QuotaTopup first = exist.get(0);
                logger.info("[额度入账] 幂等跳过 storeId={} paymentRef={} topupId={}", storeId, paymentRef, first.getId());
                return new CreditResult(false, first.getId(),
                        first.getBalanceAfter() == null ? 0L : first.getBalanceAfter());
            }
        }

        ensureStoreRow(storeId, quotaType);

        int n;
        if ("TRYON".equals(quotaType)) {
            n = sTryonRepo.addBalanceAtomic(storeId, (int) amount);
        } else {
            n = sModelRepo.addBalanceAtomic(storeId, amount);
        }
        if (n == 0) {
            throw new IllegalStateException("门店额度行更新失败 storeId=" + storeId + " quotaType=" + quotaType);
        }

        // JPQL 批量更新绕过一级缓存，必须走原生 SQL 重新落库读，否则会拿到更新前的旧值
        Long after = "TRYON".equals(quotaType) ? sTryonRepo.readBalance(storeId) : sModelRepo.readBalance(storeId);
        long balanceAfter = after == null ? 0L : after;

        QuotaTopup t = new QuotaTopup();
        t.setStoreId(storeId);
        t.setFactoryId(factoryId);
        t.setQuotaType(quotaType);
        t.setAmount(amount);
        t.setChannel(channel);
        t.setUnitPrice(unitPrice);
        t.setTotalAmount(totalAmount);
        t.setPaymentRef(paymentRef);
        t.setStatus("EFFECTIVE");
        t.setBalanceAfter(balanceAfter);
        t.setOperator(operator);
        t.setRemark(remark);
        t.setCreatedAt(LocalDateTime.now());
        topupRepo.save(t);

        logger.info("[额度入账] 成功 storeId={} quotaType={} amount={} channel={} paymentRef={} topupId={} balanceAfter={}",
                storeId, quotaType, amount, channel, paymentRef, t.getId(), balanceAfter);
        return new CreditResult(true, t.getId(), balanceAfter);
    }

    /** 工厂批发额度入账（SaaS 给工厂采购） */
    @Transactional
    public CreditResult creditFactory(Long factoryId, String quotaType, long amount, String channel,
                                      String paymentRef, BigDecimal unitPrice, BigDecimal totalAmount,
                                      String operator, String remark) {
        if (factoryId == null) {
            throw new IllegalArgumentException("工厂ID不能为空");
        }
        if (amount <= 0) {
            throw new IllegalArgumentException("入账数量必须为正：" + amount);
        }
        if (paymentRef != null && !paymentRef.trim().isEmpty()) {
            List<QuotaTopup> exist = topupRepo.findByPaymentRef(paymentRef);
            if (!exist.isEmpty()) {
                return new CreditResult(false, exist.get(0).getId(),
                        exist.get(0).getBalanceAfter() == null ? 0L : exist.get(0).getBalanceAfter());
            }
        }

        ensureFactoryRow(factoryId, quotaType);

        int n;
        if ("TRYON".equals(quotaType)) {
            n = wTryonRepo.addBalanceAtomic(factoryId, (int) amount);
        } else {
            n = wModelRepo.addBalanceAtomic(factoryId, amount);
        }
        if (n == 0) {
            throw new IllegalStateException("工厂批发额度行更新失败 factoryId=" + factoryId);
        }

        long balanceAfter = readFactoryBalance(factoryId, quotaType);

        QuotaTopup t = new QuotaTopup();
        t.setStoreId(null);
        t.setFactoryId(factoryId);
        t.setQuotaType(quotaType);
        t.setAmount(amount);
        t.setChannel(channel);
        t.setUnitPrice(unitPrice);
        t.setTotalAmount(totalAmount);
        t.setPaymentRef(paymentRef);
        t.setStatus("EFFECTIVE");
        t.setBalanceAfter(balanceAfter);
        t.setOperator(operator);
        t.setRemark(remark);
        t.setCreatedAt(LocalDateTime.now());
        topupRepo.save(t);

        logger.info("[额度入账] 工厂成功 factoryId={} quotaType={} amount={} topupId={} balanceAfter={}",
                factoryId, quotaType, amount, t.getId(), balanceAfter);
        return new CreditResult(true, t.getId(), balanceAfter);
    }

    private long readFactoryBalance(Long factoryId, String quotaType) {
        Long v = "TRYON".equals(quotaType) ? wTryonRepo.readBalance(factoryId) : wModelRepo.readBalance(factoryId);
        return v == null ? 0L : v;
    }

    private void ensureStoreRow(Long storeId, String quotaType) {
        try {
            if ("TRYON".equals(quotaType)) {
                if (sTryonRepo.findByStoreId(storeId).isPresent()) return;
                StoreQuotaTryon n = new StoreQuotaTryon();
                n.setStoreId(storeId);
                n.setBalance(0);
                n.setTotalRecharged(0);
                sTryonRepo.saveAndFlush(n);
            } else {
                if (sModelRepo.findByStoreId(storeId).isPresent()) return;
                StoreQuotaModel n = new StoreQuotaModel();
                n.setStoreId(storeId);
                n.setBalance(0L);
                n.setTotalRecharged(0L);
                sModelRepo.saveAndFlush(n);
            }
        } catch (RuntimeException e) {
            // 并发下另一个线程已建好该行，忽略即可
            logger.warn("[额度入账] 并发创建门店额度行冲突 storeId={} quotaType={}", storeId, quotaType);
        }
    }

    private void ensureFactoryRow(Long factoryId, String quotaType) {
        try {
            if ("TRYON".equals(quotaType)) {
                if (wTryonRepo.findByFactoryId(factoryId).isPresent()) return;
                WholesaleQuotaTryon n = new WholesaleQuotaTryon();
                n.setFactoryId(factoryId);
                n.setBalance(0);
                n.setTotalPurchased(0);
                wTryonRepo.saveAndFlush(n);
            } else {
                if (wModelRepo.findByFactoryId(factoryId).isPresent()) return;
                WholesaleQuotaModel n = new WholesaleQuotaModel();
                n.setFactoryId(factoryId);
                n.setBalance(0L);
                n.setTotalPurchased(0L);
                wModelRepo.saveAndFlush(n);
            }
        } catch (RuntimeException e) {
            logger.warn("[额度入账] 并发创建工厂额度行冲突 factoryId={} quotaType={}", factoryId, quotaType);
        }
    }
}
