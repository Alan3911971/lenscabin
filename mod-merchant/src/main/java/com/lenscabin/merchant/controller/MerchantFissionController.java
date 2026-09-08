package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FissionPlan;
import com.lenscabin.common.repository.FissionPlanRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

/** 门店后台 — 297裂变活动配置 */
@Controller
@RequestMapping("/merchant/fission")
public class MerchantFissionController {

    private final FissionPlanRepository planRepo;

    public MerchantFissionController(FissionPlanRepository planRepo) {
        this.planRepo = planRepo;
    }

    @GetMapping({"", "/"})
    public String index(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FissionPlan> plans = storeId != null
                ? planRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        model.addAttribute("plans", plans);
        model.addAttribute("pageTitle", "297裂变活动");
        return "fission";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required=false) Long id,
                       @RequestParam String title,
                       @RequestParam(defaultValue="知遇会员") String memberName,
                       @RequestParam(defaultValue="297.00") BigDecimal price,
                       @RequestParam(required=false) Long productId,
                       @RequestParam(defaultValue="20.00") BigDecimal level1Rate,
                       @RequestParam(defaultValue="80.00") BigDecimal level2Rate,
                       @RequestParam(defaultValue="7") Integer teamSize,
                       @RequestParam(defaultValue="180.00") BigDecimal teamBonus,
                       @RequestParam(defaultValue="2") Integer maxLevels,
                       @RequestParam(defaultValue="3") Integer dividendThresholdTeams,
                       @RequestParam(defaultValue="9") Integer dividendThresholdInvites,
                       @RequestParam(defaultValue="2.00") BigDecimal dividendRate,
                       @RequestParam(defaultValue="100.00") BigDecimal withdrawMin,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        FissionPlan p;
        if (id != null && planRepo.findById(id).isPresent()) {
            p = planRepo.findById(id).get();
        } else {
            p = new FissionPlan();
            p.setStoreId(storeId);
            p.setStatus("ACTIVE");
        }
        p.setTitle(title);
        p.setMemberName(memberName);
        p.setPrice(price);
        p.setProductId(productId);
        p.setLevel1Rate(level1Rate);
        p.setLevel2Rate(level2Rate);
        p.setTeamSize(teamSize);
        p.setTeamBonus(teamBonus);
        p.setMaxLevels(maxLevels);
        p.setDividendThresholdTeams(dividendThresholdTeams);
        p.setDividendThresholdInvites(dividendThresholdInvites);
        p.setDividendRate(dividendRate);
        p.setWithdrawMin(withdrawMin);
        planRepo.save(p);
        ra.addFlashAttribute("success", "活动配置已保存：" + title);
        return "redirect:/merchant/fission";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        planRepo.findById(id).ifPresent(p -> {
            p.setStatus("ACTIVE".equals(p.getStatus()) ? "DISABLED" : "ACTIVE");
            planRepo.save(p);
        });
        ra.addFlashAttribute("success", "活动状态已切换");
        return "redirect:/merchant/fission";
    }
}
