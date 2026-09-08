package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GroupBuyLevel;
import com.lenscabin.common.repository.GroupBuyLevelRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

/** 门店后台 — 阶梯拼团 */
@Controller
@RequestMapping("/merchant/group-buy-levels")
public class MerchantGroupBuyLevelController {

    private final GroupBuyLevelRepository levelRepo;

    public MerchantGroupBuyLevelController(GroupBuyLevelRepository levelRepo) {
        this.levelRepo = levelRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("levels", storeId != null ? levelRepo.findByStoreIdOrderByLevelNoAsc(storeId) : List.of());
        model.addAttribute("pageTitle", "阶梯拼团");
        return "group-buy-levels";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam(required = false) Long groupBuyId,
                       @RequestParam(defaultValue = "1") int levelNo,
                       @RequestParam(defaultValue = "2") int minPeople,
                       @RequestParam(defaultValue = "0.90") BigDecimal discountPercent,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        GroupBuyLevel l = id != null ? levelRepo.findById(id).orElse(new GroupBuyLevel()) : new GroupBuyLevel();
        l.setStoreId(storeId);
        l.setGroupBuyId(groupBuyId);
        l.setLevelNo(levelNo);
        l.setMinPeople(minPeople);
        l.setDiscountPercent(discountPercent);
        levelRepo.save(l);
        ra.addFlashAttribute("success", "拼团档位已保存");
        return "redirect:/merchant/group-buy-levels";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        levelRepo.findById(id).ifPresent(l -> {
            l.setStatus("ACTIVE".equals(l.getStatus()) ? "DISABLED" : "ACTIVE");
            levelRepo.save(l);
        });
        ra.addFlashAttribute("success", "档位状态已切换");
        return "redirect:/merchant/group-buy-levels";
    }
}
