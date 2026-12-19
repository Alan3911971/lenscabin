package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.data.domain.Sort;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Objects;

/**
 * SaaS后台购买记录Controller
 * 显示商家和门店的购买记录
 */
@Controller
@RequestMapping("/admin/purchase-records")
public class AdminPurchaseRecordController {

    private final QuotaPurchaseRepository quotaPurchaseRepo;
    private final StoreQuotaPurchaseRepository storeQuotaPurchaseRepo;
    private final FactoryRepository factoryRepo;
    private final StoreRepository storeRepo;

    public AdminPurchaseRecordController(QuotaPurchaseRepository quotaPurchaseRepo,
                                          StoreQuotaPurchaseRepository storeQuotaPurchaseRepo,
                                          FactoryRepository factoryRepo,
                                          StoreRepository storeRepo) {
        this.quotaPurchaseRepo = quotaPurchaseRepo;
        this.storeQuotaPurchaseRepo = storeQuotaPurchaseRepo;
        this.factoryRepo = factoryRepo;
        this.storeRepo = storeRepo;
    }

    /**
     * 购买记录列表页面
     */
    @GetMapping
    public String list(@RequestParam(required = false) String type,
                       @RequestParam(required = false) String status,
                       Model model) {
        // 默认显示商家购买记录
        if (type == null || type.isEmpty()) {
            type = "factory";
        }

        if ("factory".equals(type)) {
            // 商家购买记录
            List<QuotaPurchase> all = quotaPurchaseRepo.findAll();
            List<QuotaPurchase> purchases;
            if (status != null && !status.isEmpty()) {
                purchases = quotaPurchaseRepo.findByPaymentStatusOrderByCreatedAtDesc(status);
            } else {
                purchases = quotaPurchaseRepo.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
            }
            model.addAttribute("purchases", purchases);
            model.addAttribute("type", "factory");
            // 指标卡口径：商家购买记录全量（不受支付状态筛选影响）
            long paid = all.stream().filter(p -> "PAID".equals(p.getPaymentStatus())).count();
            long pending = all.stream().filter(p -> "PENDING".equals(p.getPaymentStatus()) || "UNPAID".equals(p.getPaymentStatus())).count();
            BigDecimal totalAmount = all.stream().map(QuotaPurchase::getTotalAmount).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("购买记录总数", all.size(), "accent"),
                    ListStats.stat("已支付", paid, "ok"),
                    ListStats.stat("待支付", pending),
                    ListStats.stat("累计金额", "¥" + totalAmount.setScale(2, RoundingMode.HALF_UP).toPlainString())
            ));
        } else {
            // 门店购买记录
            List<StoreQuotaPurchase> all = storeQuotaPurchaseRepo.findAll();
            List<StoreQuotaPurchase> storePurchases;
            if (status != null && !status.isEmpty()) {
                storePurchases = storeQuotaPurchaseRepo.findByPaymentStatusOrderByCreatedAtDesc(status);
            } else {
                storePurchases = storeQuotaPurchaseRepo.findAll(Sort.by(Sort.Direction.DESC, "createdAt"));
            }
            model.addAttribute("storePurchases", storePurchases);
            model.addAttribute("type", "store");
            // 指标卡口径：门店购买记录全量（不受支付状态筛选影响）
            long paid = all.stream().filter(p -> "PAID".equals(p.getPaymentStatus())).count();
            long pending = all.stream().filter(p -> "PENDING".equals(p.getPaymentStatus()) || "UNPAID".equals(p.getPaymentStatus())).count();
            BigDecimal totalAmount = all.stream().map(StoreQuotaPurchase::getTotalAmount).filter(Objects::nonNull)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("购买记录总数", all.size(), "accent"),
                    ListStats.stat("已支付", paid, "ok"),
                    ListStats.stat("待支付", pending),
                    ListStats.stat("累计金额", "¥" + totalAmount.setScale(2, RoundingMode.HALF_UP).toPlainString())
            ));
        }

        model.addAttribute("status", status);
        return "admin/purchase-records";
    }

    /**
     * 查看商家购买记录详情
     */
    @GetMapping("/factory/{id}")
    public String factoryDetail(@PathVariable Long id, Model model) {
        QuotaPurchase purchase = quotaPurchaseRepo.findById(id).orElse(null);
        if (purchase == null) {
            return "redirect:/admin/purchase-records";
        }

        Factory factory = factoryRepo.findById(purchase.getFactoryId()).orElse(null);
        model.addAttribute("purchase", purchase);
        model.addAttribute("factory", factory);
        return "admin/purchase-record-factory-detail";
    }

    /**
     * 查看门店购买记录详情
     */
    @GetMapping("/store/{id}")
    public String storeDetail(@PathVariable Long id, Model model) {
        StoreQuotaPurchase purchase = storeQuotaPurchaseRepo.findById(id).orElse(null);
        if (purchase == null) {
            return "redirect:/admin/purchase-records?type=store";
        }

        Store store = storeRepo.findById(purchase.getStoreId()).orElse(null);
        Factory factory = factoryRepo.findById(purchase.getFactoryId()).orElse(null);
        model.addAttribute("purchase", purchase);
        model.addAttribute("store", store);
        model.addAttribute("factory", factory);
        return "admin/purchase-record-store-detail";
    }
}
