package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

/**
 * 门店后台 — 额度管理
 * 门店查看余额、查看定价、向商家购买额度、查看消耗记录
 */
@Controller
@RequestMapping("/admin/store/quota")
public class StoreQuotaController {

    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final StoreQuotaPricingRepository pricingRepo;
    private final StoreQuotaPurchaseRepository storePurchaseRepo;
    private final QuotaConsumptionRepository consumptionRepo;

    public StoreQuotaController(StoreQuotaTryonRepository sTryonRepo,
                                StoreQuotaModelRepository sModelRepo,
                                StoreQuotaPricingRepository pricingRepo,
                                StoreQuotaPurchaseRepository storePurchaseRepo,
                                QuotaConsumptionRepository consumptionRepo) {
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.pricingRepo = pricingRepo;
        this.storePurchaseRepo = storePurchaseRepo;
        this.consumptionRepo = consumptionRepo;
    }

    // ═══════════════════════════════════════════════
    // 1. 额度总览
    // ═══════════════════════════════════════════════

    @GetMapping("")
    public String dashboard(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) { model.addAttribute("error", "未找到门店信息"); return "admin/store/quota/dashboard"; }

        StoreQuotaTryon tryon = sTryonRepo.findByStoreId(storeId).orElse(new StoreQuotaTryon());
        StoreQuotaModel qm = sModelRepo.findByStoreId(storeId).orElse(new StoreQuotaModel());

        List<QuotaConsumption> recent = consumptionRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        if (recent.size() > 20) recent = recent.subList(0, 20);

        model.addAttribute("tryon", tryon);
        model.addAttribute("quotaModel", qm);
        model.addAttribute("consumptions", recent);
        model.addAttribute("pageTitle", "额度管理");
        return "admin/store/quota/dashboard";
    }

    // ═══════════════════════════════════════════════
    // 2. 向商家购买额度
    // ═══════════════════════════════════════════════

    @GetMapping("/purchase")
    public String purchasePage(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        Long factoryId = SessionUtils.currentFactoryId();

        List<StoreQuotaPricing> pricings = factoryId != null ? pricingRepo.findByFactoryId(factoryId) : List.of();
        StoreQuotaTryon tryon = storeId != null ? sTryonRepo.findByStoreId(storeId).orElse(new StoreQuotaTryon()) : new StoreQuotaTryon();
        StoreQuotaModel qm = storeId != null ? sModelRepo.findByStoreId(storeId).orElse(new StoreQuotaModel()) : new StoreQuotaModel();
        List<StoreQuotaPurchase> history = storeId != null ? storePurchaseRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        model.addAttribute("pricings", pricings);
        model.addAttribute("tryon", tryon);
        model.addAttribute("quotaModel", qm);
        model.addAttribute("history", history);
        model.addAttribute("pageTitle", "购买额度");
        return "admin/store/quota/purchase";
    }

    @PostMapping("/purchase/create")
    public String createPurchase(@RequestParam String quotaType,
                                 @RequestParam int amount,
                                 @RequestParam(required = false) String paymentMethod,
                                 @RequestParam(required = false) String remark,
                                 RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        Long factoryId = SessionUtils.currentFactoryId();
        if (storeId == null || factoryId == null) {
            ra.addFlashAttribute("error", "未找到门店信息");
            return "redirect:/admin/store/quota/purchase";
        }
        if (amount <= 0) {
            ra.addFlashAttribute("error", "数量必须大于0");
            return "redirect:/admin/store/quota/purchase";
        }

        StoreQuotaPricing pricing = pricingRepo.findByFactoryIdAndQuotaType(factoryId, quotaType).orElse(null);
        if (pricing == null) {
            ra.addFlashAttribute("error", "商家尚未设定该类型额度价格，请联系商家设置");
            return "redirect:/admin/store/quota/purchase";
        }

        StoreQuotaPurchase p = new StoreQuotaPurchase();
        p.setStoreId(storeId);
        p.setFactoryId(factoryId);
        p.setQuotaType(quotaType);
        p.setUnitPrice(pricing.getUnitPrice());
        p.setPaymentMethod(paymentMethod);
        p.setRemark(remark);

        if ("TRYON".equals(quotaType)) {
            p.setTryonAmount(amount);
            p.setModelAmount(0L);
        } else {
            p.setModelAmount((long) amount);
            p.setTryonAmount(0);
        }
        p.setTotalAmount(pricing.getUnitPrice().multiply(BigDecimal.valueOf(amount)));
        p.setPaymentStatus("UNPAID");
        storePurchaseRepo.save(p);

        ra.addFlashAttribute("success", "购买申请已提交，等待商家确认到账");
        return "redirect:/admin/store/quota/purchase";
    }
}
