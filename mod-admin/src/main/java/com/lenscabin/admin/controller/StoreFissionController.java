package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.FissionPlan;
import com.lenscabin.common.entity.FissionReward;
import com.lenscabin.common.repository.FissionPlanRepository;
import com.lenscabin.common.repository.FissionRewardRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * 门店后台 — 裂变营销（活动 + 裂变订单/奖励，2026-08-06 reasonix）
 */
@Controller
@RequestMapping("/admin/store/fission")
public class StoreFissionController {

    private final FissionPlanRepository planRepo;
    private final FissionRewardRepository rewardRepo;

    public StoreFissionController(FissionPlanRepository planRepo, FissionRewardRepository rewardRepo) {
        this.planRepo = planRepo;
        this.rewardRepo = rewardRepo;
    }

    @GetMapping({"", "/"})
    public String index(@RequestParam(required = false) String tab, Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<FissionPlan> plans = planRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<FissionReward> rewards = new ArrayList<>();
        for (FissionPlan p : plans) {
            rewards.addAll(rewardRepo.findByPlanIdOrderByCreatedAtDesc(p.getId()));
        }
        int settledCount = (int) rewards.stream()
                .filter(r -> "SETTLED".equals(r.getStatus()) || "PAID".equals(r.getStatus())).count();
        BigDecimal pendingAmount = rewards.stream()
                .filter(r -> "PENDING".equals(r.getStatus()))
                .map(r -> r.getRewardAmount() != null ? r.getRewardAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("plans", plans);
        model.addAttribute("rewards", rewards);
        int planCount = plans.size();
        int rewardCount = rewards.size();
        model.addAttribute("planCount", planCount);
        model.addAttribute("rewardCount", rewardCount);
        model.addAttribute("settledCount", settledCount);
        model.addAttribute("pendingAmount", pendingAmount);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("裂变活动", planCount, "ok"),
                ListStats.stat("奖励记录", rewardCount, "accent"),
                ListStats.stat("已结算", settledCount),
                ListStats.stat("待结算金额", "¥" + pendingAmount.setScale(2, java.math.RoundingMode.HALF_UP), "warn")));
        model.addAttribute("tab", "orders".equals(tab) ? "orders" : "plans");
        model.addAttribute("pageTitle", "裂变营销");
        return "admin/store/fission/list";
    }

    @GetMapping("/create")
    public String create(Model model) {
        model.addAttribute("pageTitle", "新建裂变活动");
        return "admin/store/fission/form";
    }

    @PostMapping("/save")
    public String save(@RequestParam String title,
                       @RequestParam String rewardType,
                       @RequestParam BigDecimal rewardValue,
                       @RequestParam(defaultValue = "3") int maxLevels,
                       @RequestParam(required = false) BigDecimal level1Rate,
                       @RequestParam(required = false) BigDecimal level2Rate,
                       @RequestParam(required = false) BigDecimal level3Rate,
                       RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        FissionPlan p = new FissionPlan();
        p.setStoreId(storeId);
        p.setTitle(title);
        p.setRewardType(rewardType);
        p.setRewardValue(rewardValue);
        p.setMaxLevels(maxLevels);
        p.setLevel1Rate(level1Rate);
        p.setLevel2Rate(level2Rate);
        p.setLevel3Rate(level3Rate);
        p.setStatus("ACTIVE");
        planRepo.save(p);
        ra.addFlashAttribute("success", "裂变活动已创建：" + title);
        return "redirect:/admin/store/fission";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        planRepo.findById(id).ifPresent(p -> {
            p.setStatus("ACTIVE".equals(p.getStatus()) ? "DISABLED" : "ACTIVE");
            planRepo.save(p);
        });
        ra.addFlashAttribute("success", "活动状态已切换");
        return "redirect:/admin/store/fission";
    }
}
