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
import java.time.LocalDateTime;
import java.util.List;

/**
 * 商家后台 — 额度管理
 * 1. 商家向SaaS采购额度（充值）
 * 2. 商家设定门店购买单价
 * 3. 商家确认门店购买请求
 */
@Controller
@RequestMapping("/merchant")
public class MerchantQuotaController {

    private static final String KEY_TRYON_PRICE = "quota.tryon.price";
    private static final String KEY_MODEL_PRICE = "quota.model.price";
    private static final BigDecimal DEFAULT_TRYON_PRICE = new BigDecimal("0.05");
    private static final BigDecimal DEFAULT_MODEL_PRICE = new BigDecimal("0.0001");

    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final QuotaPurchaseRepository purchaseRepo;
    private final SaasConfigRepository configRepo;
    private final StoreQuotaPricingRepository pricingRepo;
    private final StoreQuotaPurchaseRepository storePurchaseRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;

    public MerchantQuotaController(WholesaleQuotaTryonRepository wTryonRepo,
                                   WholesaleQuotaModelRepository wModelRepo,
                                   QuotaPurchaseRepository purchaseRepo,
                                   SaasConfigRepository configRepo,
                                   StoreQuotaPricingRepository pricingRepo,
                                   StoreQuotaPurchaseRepository storePurchaseRepo,
                                   StoreQuotaTryonRepository sTryonRepo,
                                   StoreQuotaModelRepository sModelRepo) {
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.purchaseRepo = purchaseRepo;
        this.configRepo = configRepo;
        this.pricingRepo = pricingRepo;
        this.storePurchaseRepo = storePurchaseRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
    }

    private BigDecimal unitPrice(String key, BigDecimal defaultValue) {
        return configRepo.findByConfigKey(key)
                .map(c -> { try { return new BigDecimal(c.getConfigValue().trim()); } catch (Exception e) { return defaultValue; } })
                .orElse(defaultValue);
    }

    // ═══════════════════════════════════════════════
    // 1. 商家向SaaS采购额度（充值）
    // ═══════════════════════════════════════════════

    @GetMapping("/recharge")
    public String recharge(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("tryon", wTryonRepo.findByFactoryId(factoryId).orElse(new WholesaleQuotaTryon()));
        model.addAttribute("quotaModel", wModelRepo.findByFactoryId(factoryId).orElse(new WholesaleQuotaModel()));
        model.addAttribute("tryonUnitPrice", unitPrice(KEY_TRYON_PRICE, DEFAULT_TRYON_PRICE));
        model.addAttribute("modelUnitPrice", unitPrice(KEY_MODEL_PRICE, DEFAULT_MODEL_PRICE));
        return "recharge";
    }

    @PostMapping("/purchases/create")
    public String createPurchase(@RequestParam String quotaType,
                                 @RequestParam long amount,
                                 @RequestParam(required = false) String remark,
                                 RedirectAttributes ra) {
        if (amount <= 0) { ra.addFlashAttribute("error", "充值数量必须大于0"); return "redirect:/merchant/recharge"; }
        if (!"TRYON".equals(quotaType) && !"MODEL".equals(quotaType)) { ra.addFlashAttribute("error", "未知的额度类型"); return "redirect:/merchant/recharge"; }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        QuotaPurchase p = new QuotaPurchase();
        p.setFactoryId(factoryId);
        p.setQuotaType(quotaType);
        BigDecimal up;
        if ("TRYON".equals(quotaType)) {
            up = unitPrice(KEY_TRYON_PRICE, DEFAULT_TRYON_PRICE);
            p.setTryonAmount((int) amount); p.setModelAmount(0L);
        } else {
            up = unitPrice(KEY_MODEL_PRICE, DEFAULT_MODEL_PRICE);
            p.setModelAmount(amount); p.setTryonAmount(0);
        }
        p.setUnitPrice(up);
        p.setTotalAmount(up.multiply(BigDecimal.valueOf(amount)));
        p.setPaymentStatus("UNPAID");
        p.setOperator("商家自助充值");
        p.setRemark(remark);
        purchaseRepo.save(p);
        ra.addFlashAttribute("success", "充值申请已提交，待SaaS平台确认到账后额度自动入账");
        return "redirect:/merchant/purchases";
    }

    @GetMapping("/purchases")
    public String purchases(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<QuotaPurchase> list = purchaseRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        model.addAttribute("purchases", list);
        model.addAttribute("pageTitle", "采购记录");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量采购记录，不受页面筛选影响
        long paid = list.stream().filter(p -> "PAID".equals(p.getPaymentStatus())).count();
        long unpaid = list.stream().filter(p -> "UNPAID".equals(p.getPaymentStatus())).count();
        long refunded = list.stream().filter(p -> "REFUNDED".equals(p.getPaymentStatus())).count();
        BigDecimal total = list.stream()
                .map(p -> p.getTotalAmount() != null ? p.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("采购总数", list.size()),
                ListStats.stat("已到账", paid, "ok"),
                ListStats.stat("待确认", unpaid, "warn"),
                ListStats.stat("已退款", refunded, "danger"),
                ListStats.stat("采购总额", "¥" + total, "accent")
        ));
        return "purchases";
    }

    // ═══════════════════════════════════════════════
    // 2. 商家设定门店购买单价
    // ═══════════════════════════════════════════════

    @GetMapping("/quota/store-pricing")
    public String storePricing(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("pricings", pricingRepo.findByFactoryId(factoryId));
        // 预计算两类定价，避免模板内复杂表达式
        StoreQuotaPricing tryonPricing = pricingRepo.findByFactoryIdAndQuotaType(factoryId, "TRYON").orElse(null);
        StoreQuotaPricing modelPricing = pricingRepo.findByFactoryIdAndQuotaType(factoryId, "MODEL").orElse(null);
        model.addAttribute("tryonUnitPrice", tryonPricing != null && tryonPricing.getUnitPrice() != null
                ? tryonPricing.getUnitPrice() : new BigDecimal("0.10"));
        model.addAttribute("tryonDesc", tryonPricing != null ? tryonPricing.getDescription() : "");
        model.addAttribute("modelUnitPrice", modelPricing != null && modelPricing.getUnitPrice() != null
                ? modelPricing.getUnitPrice() : new BigDecimal("0.001"));
        model.addAttribute("modelDesc", modelPricing != null ? modelPricing.getDescription() : "");
        model.addAttribute("pageTitle", "门店额度定价");
        return "quota/store-pricing";
    }

    /**
     * 【已停用】门店额度定价
     * 2026-10-27 起工厂→门店额度转售整体取消，门店一律对 SaaS，定价不再有意义。保留页面只读查看历史定价。
     */
    @PostMapping("/quota/store-pricing/save")
    public String savePricing(@RequestParam(required = false) String quotaType,
                              @RequestParam(required = false) BigDecimal unitPrice,
                              @RequestParam(required = false) String description,
                              RedirectAttributes ra) {
        ra.addFlashAttribute("error", "门店额度定价已停用（工厂→门店转售链路已取消，门店统一对 SaaS 结算）");
        return "redirect:/merchant/quota/store-pricing";
    }

    // ═══════════════════════════════════════════════
    // 3. 商家确认门店购买请求
    // ═══════════════════════════════════════════════

    @GetMapping("/quota/store-purchases")
    public String storePurchases(@RequestParam(required = false) String status, Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<StoreQuotaPurchase> list;
        if (status != null && !status.isEmpty()) {
            list = storePurchaseRepo.findByFactoryIdAndPaymentStatusOrderByCreatedAtDesc(factoryId, status);
        } else {
            list = storePurchaseRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        }
        model.addAttribute("purchases", list);
        model.addAttribute("status", status);
        model.addAttribute("pendingCount", storePurchaseRepo.countByFactoryIdAndPaymentStatus(factoryId, "UNPAID"));
        model.addAttribute("pageTitle", "门店购买记录");
        return "quota/store-purchases";
    }

    /**
     * 【已停用】商家确认门店购买请求
     *
     * 2026-10-27 起工厂→门店转售取消，不再允许商家给门店加额度。
     * 原实现还会直接扣工厂池 + 加门店余额，双方都不是原子操作，是账实不符的来源。
     * 历史记录保留只读，不再处理任何 UNPAID 单据。
     */
    @PostMapping("/quota/store-purchases/{id}/confirm")
    public String confirmPurchase(@PathVariable Long id,
                                  @RequestParam(required = false) String confirmedBy,
                                  RedirectAttributes ra) {
        ra.addFlashAttribute("error", "工厂代门店充值已停用（2026-10-27 起工厂与门店各自对 SaaS 结算）。"
                + "该购买记录不再处理，请引导门店在门店后台自助充值。");
        return "redirect:/merchant/quota/store-purchases";
    }

    /** 【已停用】商家拒绝门店购买请求，同上，链路已整体取消 */
    @PostMapping("/quota/store-purchases/{id}/reject")
    public String rejectPurchase(@PathVariable Long id, RedirectAttributes ra) {
        ra.addFlashAttribute("error", "工厂→门店额度转售链路已停用，无需处理该记录。");
        return "redirect:/merchant/quota/store-purchases";
    }
}
