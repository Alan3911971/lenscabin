package com.lenscabin.merchant.controller;

import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.dto.fission.FissionMemberDetail;
import com.lenscabin.merchant.dto.fission.FissionMemberListItem;
import com.lenscabin.merchant.service.FissionMemberService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;
import java.util.Objects;

/** 门店后台 — 知遇会员·入会会员收益明细（预览 zySheet 的真实化版本） */
@Controller
@RequestMapping("/merchant/fission/members")
public class MerchantFissionMemberController {

    private final FissionMemberService service;

    public MerchantFissionMemberController(FissionMemberService service) {
        this.service = service;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String keyword, Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 指标卡统计口径：全量入会会员（不套关键词过滤），避免"筛一下数字就变小"的误导。
        List<FissionMemberListItem> allMembers = service.list(storeId, null);
        List<FissionMemberListItem> members = (keyword == null || keyword.isBlank())
                ? allMembers
                : service.list(storeId, keyword);

        long totalCount = allMembers.size();
        long directCount = allMembers.stream()
                .filter(m -> m.directCount != null && m.directCount > 0).count();
        long teamCount = allMembers.stream()
                .filter(m -> m.teamCount != null && m.teamCount > 0).count();
        BigDecimal balanceSum = allMembers.stream()
                .map(m -> m.balance).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal earnedSum = allMembers.stream()
                .map(m -> m.totalEarned).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("members", members);
        model.addAttribute("keyword", keyword);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("入会会员", totalCount),
                ListStats.stat("已有直推", directCount, "accent"),
                ListStats.stat("已成团", teamCount, "ok"),
                ListStats.stat("余额合计", "¥" + balanceSum, "accent"),
                ListStats.stat("分润累计", "¥" + earnedSum, "warn")
        ));
        model.addAttribute("pageTitle", "入会会员（知遇会员）");
        return "fission-members";
    }

    @GetMapping("/{id}")
    @ResponseBody
    public FissionMemberDetail detail(@PathVariable Long id) {
        return service.detail(id);
    }
}
