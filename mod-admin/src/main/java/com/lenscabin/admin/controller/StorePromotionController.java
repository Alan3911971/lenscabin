package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 营销活动 Controller（优惠券/满减/秒杀/拼团）
 */
@Controller
@RequestMapping("/admin/store/promotion")
public class StorePromotionController {

    private final StorePromotionRepository promoRepo;

    public StorePromotionController(StorePromotionRepository promoRepo) {
        this.promoRepo = promoRepo;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String type, Model model) {
        List<StorePromotion> promotions;
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (type != null && !type.isEmpty()) {
            promotions = promoRepo.findByStoreIdAndPromoTypeOrderByCreatedAtDesc(storeId, type);
        } else {
            promotions = promoRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        }
        model.addAttribute("promotions", promotions);
        // 指标卡口径：本店全量营销活动（不受 type 筛选影响）
        List<StorePromotion> all = (type == null || type.isEmpty())
                ? promotions : promoRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        long activeCount = all.stream().filter(p -> "ACTIVE".equals(p.getStatus())).count();
        long draftCount = all.stream().filter(p -> !"ACTIVE".equals(p.getStatus())
                && !"ENDED".equals(p.getStatus()) && !"CANCELLED".equals(p.getStatus())).count();
        long endedCount = all.stream().filter(p -> "ENDED".equals(p.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("活动总数", all.size(), "accent"),
                ListStats.stat("进行中", activeCount, "ok"),
                ListStats.stat("草稿", draftCount, "warn"),
                ListStats.stat("已结束", endedCount)));
        model.addAttribute("type", type);
        model.addAttribute("pageTitle", "营销活动");
        return "admin/store/promotion-list";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("pageTitle", "新建活动");
        return "admin/store/promotion-form";
    }

    @PostMapping("/save")
    public String save(@RequestParam String promoType,
                       @RequestParam String title,
                       @RequestParam(required = false) String description,
                       @RequestParam(required = false) String coverImage,
                       @RequestParam(required = false) BigDecimal discountAmount,
                       @RequestParam(required = false) BigDecimal thresholdAmount,
                       @RequestParam(required = false) BigDecimal seckillPrice,
                       @RequestParam int totalQuantity,
                       @RequestParam int limitPerPerson,
                       @RequestParam String startTime,
                       @RequestParam String endTime,
                       @RequestParam String status,
                       RedirectAttributes ra) {
        StorePromotion p = new StorePromotion();
        p.setStoreId(SessionUtils.currentStoreIdOrDefault());
        p.setPromoType(promoType);
        p.setTitle(title);
        p.setDescription(description);
        p.setCoverImage(coverImage);
        p.setDiscountAmount(discountAmount);
        p.setThresholdAmount(thresholdAmount);
        if (seckillPrice != null) p.setSeckillPrice(seckillPrice);
        p.setTotalQuantity(totalQuantity);
        p.setLimitPerPerson(limitPerPerson);
        p.setStartTime(LocalDateTime.parse(startTime));
        p.setEndTime(LocalDateTime.parse(endTime));
        p.setStatus(status);
        promoRepo.save(p);
        ra.addFlashAttribute("success", "活动创建成功");
        return "redirect:/admin/store/promotion";
    }

    @GetMapping("/edit/{id}")
    public String edit(@PathVariable Long id, Model model) {
        StorePromotion p = promoRepo.findById(id).orElse(null);
        model.addAttribute("promotion", p);
        model.addAttribute("pageTitle", "编辑活动");
        return "admin/store/promotion-form";
    }

    @PostMapping("/update/{id}")
    public String update(@PathVariable Long id,
                         @RequestParam String promoType,
                         @RequestParam String title,
                         @RequestParam(required = false) String description,
                         @RequestParam(required = false) String coverImage,
                         @RequestParam(required = false) BigDecimal discountAmount,
                         @RequestParam(required = false) BigDecimal thresholdAmount,
                         @RequestParam(required = false) BigDecimal seckillPrice,
                         @RequestParam int totalQuantity,
                         @RequestParam int limitPerPerson,
                         @RequestParam String startTime,
                         @RequestParam String endTime,
                         @RequestParam String status,
                         RedirectAttributes ra) {
        StorePromotion p = promoRepo.findById(id).orElse(null);
        if (p != null) {
            p.setPromoType(promoType); p.setTitle(title); p.setDescription(description);
            p.setCoverImage(coverImage); p.setDiscountAmount(discountAmount);
            p.setThresholdAmount(thresholdAmount);
            if (seckillPrice != null) p.setSeckillPrice(seckillPrice);
            p.setTotalQuantity(totalQuantity); p.setLimitPerPerson(limitPerPerson);
            p.setStartTime(LocalDateTime.parse(startTime));
            p.setEndTime(LocalDateTime.parse(endTime));
            p.setStatus(status);
            promoRepo.save(p);
        }
        ra.addFlashAttribute("success", "活动更新成功");
        return "redirect:/admin/store/promotion";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        promoRepo.deleteById(id);
        ra.addFlashAttribute("success", "活动已删除");
        return "redirect:/admin/store/promotion";
    }
}