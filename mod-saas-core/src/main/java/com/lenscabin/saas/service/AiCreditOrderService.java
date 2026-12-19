package com.lenscabin.saas.service;

import com.lenscabin.common.entity.AiCreditOrder;
import com.lenscabin.common.entity.AiCreditPackage;
import com.lenscabin.common.repository.AiCreditOrderRepository;
import com.lenscabin.common.repository.AiCreditPackageRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.ThreadLocalRandom;

/**
 * AI 积分购买：建单 → 微信 Native 下单 → 回调入账（2026-11-30）
 *
 * <p>三条硬约束：</p>
 * <ol>
 *   <li>订单号前缀 {@code AIC}，微信回调按前缀分发到这里，不会和门店额度充值（LC）混淆；</li>
 *   <li>入账前必须核对 {@code total_fee} 与订单 {@code amountFen} 完全相等，不等一律拒绝；</li>
 *   <li>幂等靠 UNPAID→PAID 原子翻转，影响 0 行不得再加积分。</li>
 * </ol>
 *
 * <p>价格存「分」，积分买断不过期。</p>
 */
@Service
public class AiCreditOrderService {

    private static final Logger log = LoggerFactory.getLogger(AiCreditOrderService.class);

    /** 订单号前缀，回调靠它分发 */
    public static final String ORDER_PREFIX = "AIC";

    /** 平台商户号收款，回调落到 admin 的 WechatPayCallbackController */
    private static final String NOTIFY_URL = "https://lenscabin.com/api/wechat-pay/callback";

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final AiCreditPackageRepository packageRepo;
    private final AiCreditOrderRepository orderRepo;
    private final AiCreditService creditService;
    private final WechatPayService wechatPayService;

    public AiCreditOrderService(AiCreditPackageRepository packageRepo,
                                AiCreditOrderRepository orderRepo,
                                AiCreditService creditService,
                                WechatPayService wechatPayService) {
        this.packageRepo = packageRepo;
        this.orderRepo = orderRepo;
        this.creditService = creditService;
        this.wechatPayService = wechatPayService;
    }

    public List<AiCreditPackage> enabledPackages() {
        return packageRepo.findByEnabledTrueOrderBySortNoAsc();
    }

    public AiCreditPackage packageOf(String packageKey) {
        return packageRepo.findById(packageKey).orElse(null);
    }

    /**
     * 建单（不发起支付）。订单金额与积分一律取自套餐表，绝不信任前端传值。
     */
    @Transactional
    public AiCreditOrder createOrder(Long storeId, String packageKey, Long staffId) {
        AiCreditPackage pkg = packageOf(packageKey);
        if (pkg == null || !Boolean.TRUE.equals(pkg.getEnabled())) {
            throw new IllegalArgumentException("套餐不存在或已下架");
        }
        AiCreditOrder o = new AiCreditOrder();
        o.setOrderNo(ORDER_PREFIX + LocalDateTime.now().format(TS)
                + String.format("%06d", ThreadLocalRandom.current().nextInt(1_000_000)));
        o.setStoreId(storeId);
        o.setPackageKey(pkg.getPackageKey());
        o.setCredits(pkg.getCredits());
        o.setAmountFen(pkg.getPriceFen());
        o.setStatus("UNPAID");
        o.setStaffId(staffId);
        o.setCreatedAt(LocalDateTime.now());
        return orderRepo.save(o);
    }

    /**
     * 调微信 Native 统一下单，返回 code_url（前端渲染成二维码）。
     * 返回 null 表示支付通道未配置或下单失败，调用方必须如实提示，不能假装成功。
     */
    public String nativeCodeUrl(AiCreditOrder order) {
        try {
            String desc = "AI积分-" + order.getCredits() + "分";
            return wechatPayService.createNativePayOrder(order.getOrderNo(), desc, order.getAmountFen(), NOTIFY_URL);
        } catch (Exception e) {
            log.error("[AI积分] Native 下单异常 orderNo={}", order.getOrderNo(), e);
            return null;
        }
    }

    /**
     * 支付回调入账。
     *
     * @return null 表示处理成功（含幂等重复通知）；非 null 为拒绝原因
     */
    @Transactional
    public String handlePaidNotify(String orderNo, String transactionId, String totalFee) {
        Optional<AiCreditOrder> found = orderRepo.findByOrderNo(orderNo);
        if (found.isEmpty()) {
            log.error("[AI积分] 回调订单不存在 orderNo={}", orderNo);
            return "订单不存在";
        }
        AiCreditOrder order = found.get();

        // 幂等：已入账直接确认
        if ("PAID".equals(order.getStatus())) {
            log.info("[AI积分] 订单已入账，幂等返回 orderNo={}", orderNo);
            return null;
        }

        // 金额核对：分位完全相等
        if (totalFee == null || totalFee.trim().isEmpty()) {
            log.error("[AI积分] 回调缺少 total_fee orderNo={}", orderNo);
            return "缺少金额";
        }
        int paidFen;
        try {
            paidFen = Integer.parseInt(totalFee.trim());
        } catch (NumberFormatException e) {
            log.error("[AI积分] 金额格式非法 totalFee={} orderNo={}", totalFee, orderNo);
            return "金额格式非法";
        }
        if (order.getAmountFen() == null || paidFen != order.getAmountFen()) {
            log.error("[AI积分] 金额不符，拒绝入账 orderNo={} 应付={} 实付={}",
                    orderNo, order.getAmountFen(), paidFen);
            return "金额不符";
        }

        // 抢状态：影响 0 行 = 并发已处理
        int affected = orderRepo.markPaidAtomic(orderNo,
                transactionId == null ? "-" : transactionId, LocalDateTime.now());
        if (affected == 0) {
            log.info("[AI积分] 状态已被并发翻转，不再重复入账 orderNo={}", orderNo);
            return null;
        }

        creditService.topup(order.getStoreId(), order.getCredits(), order.getId(),
                "购买 AI 积分 " + order.getCredits() + " 分，订单 " + orderNo);
        log.info("[AI积分] 入账成功 orderNo={} storeId={} credits={} 实付={}分",
                orderNo, order.getStoreId(), order.getCredits(), paidFen);
        return null;
    }

    public Optional<AiCreditOrder> findByOrderNo(String orderNo) {
        return orderRepo.findByOrderNo(orderNo);
    }

    public List<AiCreditOrder> recentOrders(Long storeId) {
        return orderRepo.findByStoreIdOrderByIdDesc(storeId);
    }
}
