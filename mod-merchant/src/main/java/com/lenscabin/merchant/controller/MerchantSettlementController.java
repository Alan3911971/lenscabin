package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Settlement;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.util.List;

/** 门店后台 — 对账单 */
@Controller
@RequestMapping("/merchant/settlements")
public class MerchantSettlementController {

    private final SettlementRepository settlementRepo;

    public MerchantSettlementController(SettlementRepository settlementRepo) {
        this.settlementRepo = settlementRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Settlement> list = storeId != null ? settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("settlements", list);
        model.addAttribute("pageTitle", "对账单");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量对账单，不受页面筛选影响
        long paid = list.stream().filter(s -> "PAID".equals(s.getStatus())).count();
        BigDecimal total = list.stream()
                .map(s -> s.getTotalAmount() != null ? s.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paidSum = list.stream()
                .map(s -> s.getPaidAmount() != null ? s.getPaidAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("对账单总数", list.size()),
                ListStats.stat("已结算", paid, "ok"),
                ListStats.stat("待结算", list.size() - paid, "warn"),
                ListStats.stat("对账总额", "¥" + total, "accent"),
                ListStats.stat("已付金额", "¥" + paidSum)
        ));
        return "settlements";
    }
}
