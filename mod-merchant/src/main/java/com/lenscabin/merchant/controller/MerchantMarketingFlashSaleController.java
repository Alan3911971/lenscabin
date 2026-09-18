package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 - 秒杀活动管理（营销中心） */
@Controller
@RequestMapping("/merchant/marketing/flash-sales")
public class MerchantMarketingFlashSaleController {

    private final FlashSaleRepository saleRepo;

    public MerchantMarketingFlashSaleController(FlashSaleRepository saleRepo) {
        this.saleRepo = saleRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String seckillType,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FlashSale> list = storeId != null ? saleRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        if (seckillType != null && !seckillType.isEmpty()) {
            list = list.stream().filter(s -> seckillType.equals(s.getSeckillType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(s -> channel.equals(s.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(s -> status.equals(s.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(s -> s.getProductName() != null && s.getProductName().toLowerCase().contains(kw)
                    || (s.getActivityNo() != null && s.getActivityNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }
        model.addAttribute("sales", list);
        model.addAttribute("seckillType", seckillType);
        model.addAttribute("channel", channel);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "秒杀活动");
        return "marketing/flash-sales";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String productName,
                       @RequestParam(required = false) BigDecimal originalPrice,
                       @RequestParam BigDecimal seckillPrice,
                       @RequestParam(defaultValue = "GOODS") String seckillType,
                       @RequestParam(defaultValue = "ALL") String channel,
                       @RequestParam(defaultValue = "0") int totalStock,
                       @RequestParam(defaultValue = "1") int limitPerPerson,
                       @RequestParam(defaultValue = "N") String supportCustomDegree,
                       @RequestParam(defaultValue = "N") String storeRedeemOnly,
                       @RequestParam(defaultValue = "24") Integer customDegreeDeadlineHours,
                       @RequestParam(required = false) String startTime,
                       @RequestParam(required = false) String endTime,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        FlashSale s = id != null ? saleRepo.findById(id).orElse(new FlashSale()) : new FlashSale();
        s.setStoreId(storeId != null ? storeId : 0L);
        s.setProductName(productName);
        s.setOriginalPrice(originalPrice);
        s.setSeckillPrice(seckillPrice);
        s.setSeckillType(seckillType);
        s.setChannel(channel);
        s.setTotalStock(totalStock);
        s.setLimitPerPerson(limitPerPerson);
        s.setSupportCustomDegree(supportCustomDegree);
        s.setStoreRedeemOnly(storeRedeemOnly);
        s.setCustomDegreeDeadlineHours(customDegreeDeadlineHours);
        s.setStartTime(parseTime(startTime));
        s.setEndTime(parseTime(endTime));
        s.setRemark(remark);
        if (s.getActivityNo() == null) s.setActivityNo("SEC" + System.currentTimeMillis());
        if (status != null && !status.isEmpty()) s.setStatus(status);
        else if (s.getStatus() == null) s.setStatus("DRAFT");
        saleRepo.save(s);
        ra.addFlashAttribute("success", "秒杀活动已保存：" + productName);
        return "redirect:/merchant/marketing/flash-sales";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        saleRepo.findById(id).ifPresent(s -> {
            s.setStatus("ACTIVE".equals(s.getStatus()) ? "DRAFT" : "ACTIVE");
            saleRepo.save(s);
        });
        ra.addFlashAttribute("success", "秒杀活动状态已切换");
        return "redirect:/merchant/marketing/flash-sales";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        saleRepo.findById(id).ifPresent(s -> {
            if (storeId == null || storeId.equals(s.getStoreId())) {
                saleRepo.delete(s);
                ra.addFlashAttribute("success", "秒杀活动已删除：" + s.getProductName());
            } else {
                ra.addFlashAttribute("error", "无权删除该活动");
            }
        });
        return "redirect:/merchant/marketing/flash-sales";
    }

    private LocalDateTime parseTime(String t) {
        if (t == null || t.isBlank()) return null;
        return t.length() == 16 ? LocalDateTime.parse(t + ":00") : LocalDateTime.parse(t);
    }
}
