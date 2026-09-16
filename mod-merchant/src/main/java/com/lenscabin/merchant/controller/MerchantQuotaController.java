package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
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
        model.addAttribute("purchases", purchaseRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId));
        model.addAttribute("pageTitle", "采购记录");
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

    @PostMapping("/quota/store-pricing/save")
    public String savePricing(@RequestParam String quotaType,
                              @RequestParam BigDecimal unitPrice,
                              @RequestParam(required = false) String description,
                              RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        StoreQuotaPricing p = pricingRepo.findByFactoryIdAndQuotaType(factoryId, quotaType)
                .orElseGet(() -> {
                    StoreQuotaPricing n = new StoreQuotaPricing();
                    n.setFactoryId(factoryId);
                    n.setQuotaType(quotaType);
                    return n;
                });
        p.setUnitPrice(unitPrice);
        p.setDescription(description);
        pricingRepo.save(p);
        ra.addFlashAttribute("success", "定价已保存");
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

    @PostMapping("/quota/store-purchases/{id}/confirm")
    public String confirmPurchase(@PathVariable Long id,
                                  @RequestParam(required = false) String confirmedBy,
                                  RedirectAttributes ra) {
        StoreQuotaPurchase p = storePurchaseRepo.findById(id).orElse(null);
        if (p == null || !"UNPAID".equals(p.getPaymentStatus())) {
            ra.addFlashAttribute("error", "记录不存在或已处理");
            return "redirect:/merchant/quota/store-purchases";
        }

        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (!factoryId.equals(p.getFactoryId())) {
            ra.addFlashAttribute("error", "无权操作");
            return "redirect:/merchant/quota/store-purchases";
        }

        // 检查商家余额是否充足
        if ("TRYON".equals(p.getQuotaType())) {
            WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId).orElse(null);
            if (wqt == null || wqt.getBalance() < p.getTryonAmount()) {
                ra.addFlashAttribute("error", "商家试戴额度不足，请先向SaaS采购");
                return "redirect:/merchant/quota/store-purchases";
            }
            // 扣商家余额
            wqt.setBalance(wqt.getBalance() - p.getTryonAmount());
            wqt.setTotalDistributed(wqt.getTotalDistributed() + p.getTryonAmount());
            wTryonRepo.save(wqt);
            // 加门店余额
            StoreQuotaTryon s = sTryonRepo.findByStoreId(p.getStoreId()).orElseGet(() -> {
                StoreQuotaTryon n = new StoreQuotaTryon(); n.setStoreId(p.getStoreId()); return n;
            });
            s.setBalance(s.getBalance() + p.getTryonAmount());
            s.setTotalRecharged(s.getTotalRecharged() + p.getTryonAmount());
            sTryonRepo.save(s);
        } else {
            WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId).orElse(null);
            if (wqm == null || wqm.getBalance() < p.getModelAmount()) {
                ra.addFlashAttribute("error", "商家Token额度不足，请先向SaaS采购");
                return "redirect:/merchant/quota/store-purchases";
            }
            wqm.setBalance(wqm.getBalance() - p.getModelAmount());
            wqm.setTotalDistributed(wqm.getTotalDistributed() + p.getModelAmount());
            wModelRepo.save(wqm);
            StoreQuotaModel s = sModelRepo.findByStoreId(p.getStoreId()).orElseGet(() -> {
                StoreQuotaModel n = new StoreQuotaModel(); n.setStoreId(p.getStoreId()); return n;
            });
            s.setBalance(s.getBalance() + p.getModelAmount());
            s.setTotalRecharged(s.getTotalRecharged() + p.getModelAmount());
            sModelRepo.save(s);
        }

        p.setPaymentStatus("PAID");
        p.setConfirmedBy(confirmedBy != null ? confirmedBy : "商家确认");
        p.setConfirmedAt(LocalDateTime.now());
        storePurchaseRepo.save(p);

        ra.addFlashAttribute("success", "已确认到账，门店余额已增加");
        return "redirect:/merchant/quota/store-purchases";
    }

    @PostMapping("/quota/store-purchases/{id}/reject")
    public String rejectPurchase(@PathVariable Long id, RedirectAttributes ra) {
        StoreQuotaPurchase p = storePurchaseRepo.findById(id).orElse(null);
        if (p == null || !"UNPAID".equals(p.getPaymentStatus())) {
            ra.addFlashAttribute("error", "记录不存在或已处理");
            return "redirect:/merchant/quota/store-purchases";
        }
        p.setPaymentStatus("REJECTED");
        storePurchaseRepo.save(p);
        ra.addFlashAttribute("success", "已拒绝");
        return "redirect:/merchant/quota/store-purchases";
    }
}
