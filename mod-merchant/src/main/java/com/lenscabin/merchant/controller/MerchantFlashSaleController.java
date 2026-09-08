package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.repository.FlashSaleRepository;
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
        model.addAttribute("sales", sales);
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
