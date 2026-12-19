package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

/** 门店后台 — 秒杀活动管理 */
@Controller
@RequestMapping("/merchant/flash-sale")
public class MerchantFlashSaleController {

    private final FlashSaleRepository saleRepo;

    public MerchantFlashSaleController(FlashSaleRepository saleRepo) {
        this.saleRepo = saleRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FlashSale> sales = storeId != null
                ? saleRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        // 指标卡统计口径：全量秒杀活动（列表本就无筛选，全量=当前列表）
        long totalCount = sales.size();
        long activeCount = sales.stream().filter(s -> "ACTIVE".equals(s.getStatus())).count();
        long endedCount = sales.stream()
                .filter(s -> "ENDED".equals(s.getStatus()) || "CANCELLED".equals(s.getStatus())).count();
        int totalStock = sales.stream().mapToInt(FlashSale::getTotalStock).sum();
        int soldStock = sales.stream().mapToInt(FlashSale::getSoldStock).sum();

        model.addAttribute("sales", sales);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("秒杀活动", totalCount),
                ListStats.stat("进行中", activeCount, "ok"),
                ListStats.stat("已结束", endedCount),
                ListStats.stat("总库存", totalStock),
                ListStats.stat("已售数量", soldStock, "accent")
        ));
        model.addAttribute("pageTitle", "秒杀订单");
        return "flash-sale";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String productName,
                       @RequestParam(required = false) BigDecimal originalPrice,
                       @RequestParam BigDecimal seckillPrice,
                       @RequestParam int totalStock,
                       @RequestParam(defaultValue = "ACTIVE") String status,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        FlashSale s = id != null ? saleRepo.findById(id).orElse(new FlashSale()) : new FlashSale();
        s.setStoreId(storeId);
        s.setProductId(0L);
        s.setProductName(productName);
        s.setOriginalPrice(originalPrice);
        s.setSeckillPrice(seckillPrice);
        s.setTotalStock(totalStock);
        s.setStatus(status);
        saleRepo.save(s);
        ra.addFlashAttribute("success", "秒杀活动已保存");
        return "redirect:/merchant/flash-sale";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        saleRepo.findById(id).ifPresent(s -> {
            s.setStatus("ACTIVE".equals(s.getStatus()) ? "DISABLED" : "ACTIVE");
            saleRepo.save(s);
        });
        ra.addFlashAttribute("success", "活动状态已切换");
        return "redirect:/merchant/flash-sale";
    }
}
