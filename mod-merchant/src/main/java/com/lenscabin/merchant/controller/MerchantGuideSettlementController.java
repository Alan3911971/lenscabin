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
import java.util.Objects;

/** 门店后台 — 导购佣金结算 */
@Controller
@RequestMapping("/merchant/guide-settlements")
public class MerchantGuideSettlementController {

    private final SettlementRepository settlementRepo;

    public MerchantGuideSettlementController(SettlementRepository settlementRepo) {
        this.settlementRepo = settlementRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Settlement> list = storeId != null ? settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        // 指标卡统计口径：全量结算单（列表本就无筛选，全量=当前列表）
        long totalCount = list.size();
        long paidCount = list.stream().filter(s -> "PAID".equals(s.getStatus())).count();
        BigDecimal totalAmount = list.stream()
                .map(Settlement::getTotalAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal paidAmount = list.stream()
                .map(Settlement::getPaidAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("settlements", list);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("结算单数", totalCount),
                ListStats.stat("已结算", paidCount, "ok"),
                ListStats.stat("待结算", totalCount - paidCount, "warn"),
                ListStats.stat("结算总额", "¥" + totalAmount, "accent"),
                ListStats.stat("已付金额", "¥" + paidAmount)
        ));
        model.addAttribute("pageTitle", "导购佣金结算");
        return "guide-settlements";
    }
}
