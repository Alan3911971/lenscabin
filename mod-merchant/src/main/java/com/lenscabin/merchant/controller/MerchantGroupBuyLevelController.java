package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GroupBuyLevel;
import com.lenscabin.common.repository.GroupBuyLevelRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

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
        List<GroupBuyLevel> levels = storeId != null ? levelRepo.findByStoreIdOrderByLevelNoAsc(storeId) : List.of();
        // 指标卡统计口径：全量拼团档位（列表本就无筛选，全量=当前列表）
        long totalCount = levels.size();
        long activeCount = levels.stream().filter(l -> "ACTIVE".equals(l.getStatus())).count();
        int minPeople = levels.stream().mapToInt(GroupBuyLevel::getMinPeople).min().orElse(0);
        BigDecimal lowestDiscount = levels.stream()
                .map(GroupBuyLevel::getDiscountPercent).filter(Objects::nonNull)
                .min(BigDecimal::compareTo).orElse(BigDecimal.ZERO);

        model.addAttribute("levels", levels);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("档位总数", totalCount),
                ListStats.stat("启用中", activeCount, "ok"),
                ListStats.stat("已停用", totalCount - activeCount),
                ListStats.stat("最低成团人数", minPeople + " 人"),
                ListStats.stat("最低折扣", lowestDiscount.toPlainString(), "accent")
        ));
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
