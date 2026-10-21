package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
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

    @PostMapping("/stores/recharge")
    public String storeRecharge(@RequestParam Long storeId,
                                @RequestParam String quotaType,
                                @RequestParam int amount,
                                RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId).orElse(null);
        WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId).orElse(null);

        if ("TRYON".equals(quotaType)) {
            if (wqt != null && wqt.getBalance() >= amount) {
                wqt.setBalance(wqt.getBalance() - amount);
                wqt.setTotalDistributed(wqt.getTotalDistributed() + amount);
                wTryonRepo.save(wqt);

                StoreQuotaTryon s = sTryonRepo.findByStoreId(storeId).orElseGet(() -> {
                    StoreQuotaTryon n = new StoreQuotaTryon();
                    n.setStoreId(storeId);
                    return n;
                });
                s.setBalance(s.getBalance() + amount);
                s.setTotalRecharged(s.getTotalRecharged() + amount);
                sTryonRepo.save(s);
                QuotaConsumption qc = new QuotaConsumption();
                qc.setStoreId(storeId);
                qc.setQuotaType("TRYON");
                qc.setTryonCount(amount);
                qc.setSource("MERCHANT_RECHARGE");
                qc.setRemark("商家给门店充值 " + amount + " 次");
                consumptionRepo.save(qc);
                ra.addFlashAttribute("success", "充值成功: " + amount + "次");
            } else {
                ra.addFlashAttribute("error", "商家额度不足");
            }
        } else {
            if (wqm != null && wqm.getBalance() >= amount) {
                wqm.setBalance(wqm.getBalance() - amount);
                wqm.setTotalDistributed(wqm.getTotalDistributed() + amount);
                wModelRepo.save(wqm);

                StoreQuotaModel s = sModelRepo.findByStoreId(storeId).orElseGet(() -> {
                    StoreQuotaModel n = new StoreQuotaModel();
                    n.setStoreId(storeId);
                    return n;
                });
                s.setBalance(s.getBalance() + amount);
                s.setTotalRecharged(s.getTotalRecharged() + amount);
                sModelRepo.save(s);
                ra.addFlashAttribute("success", "充值成功: " + amount + " token");
            } else {
                ra.addFlashAttribute("error", "商家额度不足");
            }
        }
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
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
        List<Map<String, Object>> storeQuotas = new ArrayList<>();
        for (Store s : stores) {
            Map<String, Object> sq = new LinkedHashMap<>();
            sq.put("storeName", s.getStoreName());
            StoreQuotaTryon st = sTryonRepo.findByStoreId(s.getId()).orElse(new StoreQuotaTryon());
            sq.put("tryonBalance", st.getBalance());
            StoreQuotaModel sm = sModelRepo.findByStoreId(s.getId()).orElse(new StoreQuotaModel());
            sq.put("modelBalance", sm.getBalance());
            storeQuotas.add(sq);
        }

        // 获取财务对账数据 - 订单收款明细
        List<SpectacleOrder> allOrders = orderRepo.findAll().stream()
                .sorted(Comparator.comparing(SpectacleOrder::getCreatedAt).reversed())
                .limit(50)
                .collect(Collectors.toList());

        // 财务统计
        java.math.BigDecimal totalOrderAmount = allOrders.stream()
                .map(SpectacleOrder::getTotalAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal totalPaidAmount = allOrders.stream()
                .map(SpectacleOrder::getActualPayAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal totalRefundAmount = allOrders.stream()
                .filter(o -> "REFUNDED".equals(o.getStatus()))
                .map(SpectacleOrder::getActualPayAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long totalOrderCount = allOrders.size();

        model.addAttribute("tryon", wqt);
        model.addAttribute("quotaModel", wqm);
        model.addAttribute("storeQuotas", storeQuotas);
        model.addAttribute("orders", allOrders);
        model.addAttribute("totalOrderAmount", totalOrderAmount);
        model.addAttribute("totalPaidAmount", totalPaidAmount);
        model.addAttribute("totalRefundAmount", totalRefundAmount);
        model.addAttribute("totalOrderCount", totalOrderCount);
        model.addAttribute("pageTitle", "财务对账");
        return "finance";
    }

    // ─── 收费管理 ───

    @GetMapping("/payments")
    public String payments(Model model,
                           @RequestParam(required = false) String platform,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) String keyword) {
        // 获取所有支付记录
        List<PaymentRecord> allPayments = paymentRepo.findAll().stream()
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
        return "purchases";
    }
}
