package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GroupBuy;
import com.lenscabin.common.repository.GroupBuyRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** 门店后台 — 拼团活动管理 */
@Controller
@RequestMapping("/merchant/group-buy")
public class MerchantGroupBuyController {

    private final GroupBuyRepository groupRepo;

    public MerchantGroupBuyController(GroupBuyRepository groupRepo) {
        this.groupRepo = groupRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<GroupBuy> groups = storeId != null
                ? groupRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        // 指标卡统计口径：全量拼团活动（列表本就无筛选，全量=当前列表）
        long totalCount = groups.size();
        long activeCount = groups.stream().filter(g -> "ACTIVE".equals(g.getStatus())).count();
        int formedGroups = groups.stream().mapToInt(GroupBuy::getFormedGroups).sum();
        int orderCount = groups.stream().mapToInt(GroupBuy::getOrderCount).sum();
        BigDecimal saleAmount = groups.stream()
                .map(GroupBuy::getSaleAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("groups", groups);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("拼团活动", totalCount),
                ListStats.stat("进行中", activeCount, "ok"),
                ListStats.stat("已成团数", formedGroups, "accent"),
                ListStats.stat("活动订单数", orderCount),
                ListStats.stat("活动销售额", "¥" + saleAmount)
        ));
        model.addAttribute("pageTitle", "拼团订单");
        return "group-buy";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String productName,
                       @RequestParam(required = false) BigDecimal originalPrice,
                       @RequestParam BigDecimal groupPrice,
                       @RequestParam(defaultValue = "2") int groupSize,
                       @RequestParam(defaultValue = "ACTIVE") String status,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        GroupBuy g = id != null ? groupRepo.findById(id).orElse(new GroupBuy()) : new GroupBuy();
        g.setStoreId(storeId);
        g.setProductId(0L);
        g.setProductName(productName);
        g.setOriginalPrice(originalPrice);
        g.setGroupPrice(groupPrice);
        g.setGroupSize(groupSize);
        g.setStatus(status);
        groupRepo.save(g);
        ra.addFlashAttribute("success", "拼团活动已保存");
        return "redirect:/merchant/group-buy";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        groupRepo.findById(id).ifPresent(g -> {
            g.setStatus("ACTIVE".equals(g.getStatus()) ? "DISABLED" : "ACTIVE");
            groupRepo.save(g);
        });
        ra.addFlashAttribute("success", "活动状态已切换");
        return "redirect:/merchant/group-buy";
    }
}
