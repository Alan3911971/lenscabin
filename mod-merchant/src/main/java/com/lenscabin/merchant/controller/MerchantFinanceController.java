package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 财务与配额（2026-10-21 从 MerchantStoreController 拆分，P1 第 5 期）
 *
 * <p>原 1487 行巨类按职责域拆分，本类承接「财务/配额」域：
 * 门店充值、财务对账、收费管理、采购记录。类级映射 /merchant 与原巨类一致，
 * 方法路径 /stores/recharge、/finance、/payments、/purchases-old 保持不变。
 */
@Controller
@RequestMapping("/merchant")
public class MerchantFinanceController {

    private final StoreRepository storeRepo;
    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final QuotaPurchaseRepository purchaseRepo;
    private final SpectacleOrderRepository orderRepo;
    private final PaymentRecordRepository paymentRepo;

    public MerchantFinanceController(StoreRepository storeRepo,
                                     WholesaleQuotaTryonRepository wTryonRepo,
                                     WholesaleQuotaModelRepository wModelRepo,
                                     StoreQuotaTryonRepository sTryonRepo,
                                     StoreQuotaModelRepository sModelRepo,
                                     QuotaConsumptionRepository consumptionRepo,
                                     QuotaPurchaseRepository purchaseRepo,
                                     SpectacleOrderRepository orderRepo,
                                     PaymentRecordRepository paymentRepo) {
        this.storeRepo = storeRepo;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.consumptionRepo = consumptionRepo;
        this.purchaseRepo = purchaseRepo;
        this.orderRepo = orderRepo;
        this.paymentRepo = paymentRepo;
    }

    /**
     * 【已停用】商家给门店充值
     *
     * 2026-10-27 起「工厂与门店各自对 SaaS 结算」，工厂→门店的额度转售链路整体关闭。
     * 停用原因：该接口原先直接加减两个余额表且无台账凭证，是账实不符的来源之一。
     * 门店需要额度请走：① 门店后台微信自助充值（留下支付凭证）；② SaaS 后台直充（留 SAAS_MANUAL 台账）。
     */
    @PostMapping("/stores/recharge")
    public String storeRecharge(@RequestParam Long storeId,
                                @RequestParam(required = false) String quotaType,
                                @RequestParam(required = false, defaultValue = "0") Integer amount,
                                RedirectAttributes ra) {
        ra.addFlashAttribute("error", "工厂代门店充值已停用（2026-10-27 起工厂与门店各自对 SaaS 结算）。"
                + "请引导门店在门店后台自助充值，或联系 SaaS 平台开通额度。");
        return "redirect:/merchant/stores/" + storeId;
    }

    // ─── 财务 ───

    @GetMapping("/finance")
    public String finance(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId)
                .orElse(new WholesaleQuotaTryon());
        WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId)
                .orElse(new WholesaleQuotaModel());

        // 获取当前商家旗下门店的真实额度数据
        // 2026-12-02 数据口径：二级分店只看自己，母店/厂商管理员看旗下全部门店（与 App 订单口径一致）
        Set<Long> visibleStoreIds = MerchantOrderController.visibleStoreIds(storeRepo);
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId).stream()
                .filter(s -> visibleStoreIds.isEmpty() || visibleStoreIds.contains(s.getId()))
                .collect(Collectors.toList());
        List<Map<String, Object>> storeQuotas = new ArrayList<>();
        for (Store s : stores) {
            Map<String, Object> sq = new LinkedHashMap<>();
            sq.put("storeId", s.getId());
            sq.put("storeName", s.getStoreName());
            StoreQuotaTryon st = sTryonRepo.findByStoreId(s.getId()).orElse(new StoreQuotaTryon());
            sq.put("tryonBalance", st.getBalance());
            StoreQuotaModel sm = sModelRepo.findByStoreId(s.getId()).orElse(new StoreQuotaModel());
            sq.put("modelBalance", sm.getBalance());
            storeQuotas.add(sq);
        }

        // 获取财务对账数据 - 订单收款明细（只取可见门店，避免二级店看到母店/其他店订单）
        // 全量口径：visibleOrders 是可见门店的全部订单（指标卡统计用这个，不受表格 50 条窗口影响）
        List<SpectacleOrder> visibleOrders = orderRepo.findAll((root, q, cb) ->
                        visibleStoreIds.isEmpty() ? cb.disjunction() : root.get("storeId").in(visibleStoreIds))
                .stream()
                .sorted(Comparator.comparing(SpectacleOrder::getCreatedAt).reversed())
                .collect(Collectors.toList());
        // 表格只展示最近 50 条
        List<SpectacleOrder> allOrders = visibleOrders.stream().limit(50).collect(Collectors.toList());

        // 财务统计（全量口径）
        java.math.BigDecimal totalOrderAmount = visibleOrders.stream()
                .map(SpectacleOrder::getTotalAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal totalPaidAmount = visibleOrders.stream()
                .map(SpectacleOrder::getActualPayAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal totalRefundAmount = visibleOrders.stream()
                .filter(o -> "REFUNDED".equals(o.getStatus()))
                .map(SpectacleOrder::getActualPayAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long totalOrderCount = visibleOrders.size();

        model.addAttribute("tryon", wqt);
        model.addAttribute("quotaModel", wqm);
        model.addAttribute("storeQuotas", storeQuotas);
        model.addAttribute("orders", allOrders);
        model.addAttribute("totalOrderAmount", totalOrderAmount);
        model.addAttribute("totalPaidAmount", totalPaidAmount);
        model.addAttribute("totalRefundAmount", totalRefundAmount);
        model.addAttribute("totalOrderCount", totalOrderCount);
        model.addAttribute("pageTitle", "财务对账");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量可见门店订单
        java.math.RoundingMode rm = java.math.RoundingMode.HALF_UP;
        java.math.BigDecimal netPaid = totalPaidAmount.subtract(totalRefundAmount);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("订单总金额", "¥" + totalOrderAmount.setScale(2, rm), "accent"),
                ListStats.stat("实收金额", "¥" + totalPaidAmount.setScale(2, rm), "ok"),
                ListStats.stat("退款金额", "¥" + totalRefundAmount.setScale(2, rm), "danger"),
                ListStats.stat("净收款", "¥" + netPaid.setScale(2, rm)),
                ListStats.stat("订单总数", totalOrderCount),
                ListStats.stat("覆盖门店", stores.size())
        ));
        return "finance";
    }

    // ─── 收费管理 ───

    @GetMapping("/payments")
    public String payments(Model model,
                           @RequestParam(required = false) String platform,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) String keyword) {
        /* 2026-12-02 二级分店数据隔离：先按可见门店圈出订单，再取这些订单的支付流水。
           原来直接 paymentRepo.findAll()，二级店主会看到母店 865 的全部收款记录。 */
        Set<Long> storeIds = MerchantOrderController.visibleStoreIds(storeRepo);
        Set<Long> visibleOrderIds = storeIds.isEmpty() ? Set.of()
                : orderRepo.findAll().stream()
                    .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                    .map(SpectacleOrder::getId)
                    .collect(Collectors.toSet());
        List<PaymentRecord> allPayments = paymentRepo.findAll().stream()
                .filter(p -> visibleOrderIds.contains(p.getOrderId()))
                .sorted(Comparator.comparing(PaymentRecord::getCreatedAt).reversed())
                .collect(Collectors.toList());

        // 筛选
        List<PaymentRecord> filtered = allPayments;
        if (platform != null && !platform.isEmpty()) {
            filtered = filtered.stream().filter(p -> platform.equals(p.getPlatform())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            filtered = filtered.stream().filter(p -> status.equals(p.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            final String kw = keyword;
            filtered = filtered.stream()
                    .filter(p -> (p.getOutTradeNo() != null && p.getOutTradeNo().contains(kw))
                              || (p.getTransactionId() != null && p.getTransactionId().contains(kw))
                              || String.valueOf(p.getOrderId()).contains(kw))
                    .collect(Collectors.toList());
        }

        // 统计
        java.math.BigDecimal totalAmount = filtered.stream()
                .filter(p -> "PAID".equals(p.getStatus()))
                .map(PaymentRecord::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long totalCount = filtered.stream().filter(p -> "PAID".equals(p.getStatus())).count();
        java.math.BigDecimal wechatAmount = filtered.stream()
                .filter(p -> "PAID".equals(p.getStatus()) && "WECHAT".equals(p.getPlatform()))
                .map(PaymentRecord::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal alipayAmount = filtered.stream()
                .filter(p -> "PAID".equals(p.getStatus()) && "ALIPAY".equals(p.getPlatform()))
                .map(PaymentRecord::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

        model.addAttribute("payments", filtered);
        model.addAttribute("totalAmount", totalAmount);
        model.addAttribute("totalCount", totalCount);
        model.addAttribute("wechatAmount", wechatAmount);
        model.addAttribute("alipayAmount", alipayAmount);
        model.addAttribute("platform", platform);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "收费管理");
        return "payments";
    }

    // ─── 采购记录 ───
    // 注意：原 /purchases 路径与 MerchantQuotaController.purchases() 冲突，已改为 /purchases-old

    @GetMapping("/purchases-old")
    public String purchases(Model model) {
        List<QuotaPurchase> list = purchaseRepo.findByFactoryIdOrderByCreatedAtDesc(
                MerchantSessionUtils.currentFactoryId());
        model.addAttribute("purchases", list);
        model.addAttribute("pageTitle", "采购记录");
        // 指标卡（2026-12-17 列表页标准块）：与 /merchant/purchases 同一模板、同一口径
        long paid = list.stream().filter(p -> "PAID".equals(p.getPaymentStatus())).count();
        long unpaid = list.stream().filter(p -> "UNPAID".equals(p.getPaymentStatus())).count();
        long refunded = list.stream().filter(p -> "REFUNDED".equals(p.getPaymentStatus())).count();
        BigDecimal total = list.stream()
                .map(p -> p.getTotalAmount() != null ? p.getTotalAmount() : java.math.BigDecimal.ZERO)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("采购总数", list.size()),
                ListStats.stat("已到账", paid, "ok"),
                ListStats.stat("待确认", unpaid, "warn"),
                ListStats.stat("已退款", refunded, "danger"),
                ListStats.stat("采购总额", "¥" + total, "accent")
        ));
        return "purchases";
    }
}
