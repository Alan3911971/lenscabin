package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.StoreProduct;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreProductRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/** 商家后台 — 库存总览 */
@Controller
@RequestMapping("/merchant/inventory/overview")
public class MerchantInventoryOverviewController {

    private final StoreProductRepository storeProductRepo;
    private final InboundOrderRepository inboundRepo;
    private final OutboundOrderRepository outboundRepo;

    public MerchantInventoryOverviewController(StoreProductRepository storeProductRepo,
                                               InboundOrderRepository inboundRepo,
                                               OutboundOrderRepository outboundRepo) {
        this.storeProductRepo = storeProductRepo;
        this.inboundRepo = inboundRepo;
        this.outboundRepo = outboundRepo;
    }

    @GetMapping("")
    public String overview(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreProduct> products = storeId != null ? storeProductRepo.findByStoreId(storeId) : List.of();

        int totalSku = products.size();
        int totalStock = products.stream().mapToInt(sp -> sp.getTotalStock() != null ? sp.getTotalStock() : 0).sum();
        int availableStock = products.stream().mapToInt(sp -> sp.getAvailableStock() != null ? sp.getAvailableStock() : 0).sum();
        int lockedStock = products.stream().mapToInt(sp -> sp.getLockedStock() != null ? sp.getLockedStock() : 0).sum();
        int warningCount = products.stream().filter(sp ->
            (sp.getSafetyStock() == null ? 10 : sp.getSafetyStock()) > 0 &&
            (sp.getAvailableStock() != null ? sp.getAvailableStock() : 0) <= (sp.getSafetyStock() == null ? 10 : sp.getSafetyStock())
        ).toList().size();
        BigDecimal totalValue = products.stream()
            .map(sp -> sp.getCostPrice() != null && sp.getTotalStock() != null ? sp.getCostPrice().multiply(new BigDecimal(sp.getTotalStock())) : BigDecimal.ZERO)
            .reduce(BigDecimal.ZERO, BigDecimal::add);

        List<InboundOrder> inbounds = storeId != null ? inboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<OutboundOrder> outbounds = storeId != null ? outboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        int inboundPending = inbounds.stream().filter(o -> "PENDING".equals(o.getStatus())).toList().size();
        int outboundPending = outbounds.stream().filter(o -> "PENDING".equals(o.getStatus())).toList().size();

        model.addAttribute("products", products);
        model.addAttribute("totalSku", totalSku);
        model.addAttribute("totalStock", totalStock);
        model.addAttribute("availableStock", availableStock);
        model.addAttribute("lockedStock", lockedStock);
        model.addAttribute("warningCount", warningCount);
        model.addAttribute("totalValue", totalValue);
        model.addAttribute("inboundPending", inboundPending);
        model.addAttribute("outboundPending", outboundPending);
        model.addAttribute("inbounds", inbounds.stream().limit(5).toList());
        model.addAttribute("outbounds", outbounds.stream().limit(5).toList());
        // 指标卡统计口径：当前门店全量库存（页面无筛选条件，全量=当前列表）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("库存SKU", totalSku),
                ListStats.stat("总库存", totalStock + " 件", "accent"),
                ListStats.stat("可用库存", availableStock + " 件", "ok"),
                ListStats.stat("锁定库存", lockedStock + " 件", "warn"),
                ListStats.stat("库存预警", warningCount, "danger"),
                ListStats.stat("待审入库", inboundPending),
                ListStats.stat("待审出库", outboundPending)
        ));
        model.addAttribute("pageTitle", "库存总览");
        return "inventory-overview";
    }

    /** 商品库存详情：显示该商品的所有入库、出库明细 */
    @GetMapping("/product/{id}")
    public String productDetail(@PathVariable Long id, Model model) {
        StoreProduct product = storeProductRepo.findById(id).orElse(null);
        if (product == null) {
            return "redirect:/merchant/inventory/overview";
        }

        Long storeId = MerchantSessionUtils.currentStoreId();

        // 查找包含该商品的入库单
        List<InboundOrder> allInbounds = storeId != null ? inboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<InboundOrder> productInbounds = new ArrayList<>();
        for (InboundOrder o : allInbounds) {
            if (o.getItemsJson() != null && o.getItemsJson().contains("\"id\":" + product.getMerchantProductId())) {
                productInbounds.add(o);
            }
        }

        // 查找包含该商品的出库单
        List<OutboundOrder> allOutbounds = storeId != null ? outboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<OutboundOrder> productOutbounds = new ArrayList<>();
        for (OutboundOrder o : allOutbounds) {
            if (o.getItemsJson() != null && o.getItemsJson().contains("\"id\":" + product.getMerchantProductId())) {
                productOutbounds.add(o);
            }
        }

        model.addAttribute("product", product);
        model.addAttribute("inbounds", productInbounds);
        model.addAttribute("outbounds", productOutbounds);
        // 指标卡统计口径：该商品的全量出入库明细（页面无筛选条件，全量=当前列表）
        int inboundQty = productInbounds.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();
        int outboundQty = productOutbounds.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总库存", (product.getTotalStock() != null ? product.getTotalStock() : 0) + " 件", "accent"),
                ListStats.stat("可用库存", (product.getAvailableStock() != null ? product.getAvailableStock() : 0) + " 件", "ok"),
                ListStats.stat("锁定库存", (product.getLockedStock() != null ? product.getLockedStock() : 0) + " 件", "warn"),
                ListStats.stat("入库记录", productInbounds.size()),
                ListStats.stat("出库记录", productOutbounds.size()),
                ListStats.stat("累计入库", inboundQty + " 件"),
                ListStats.stat("累计出库", outboundQty + " 件")
        ));
        model.addAttribute("pageTitle", "商品库存详情 - " + product.getProductName());
        return "inventory-product-detail";
    }
}
