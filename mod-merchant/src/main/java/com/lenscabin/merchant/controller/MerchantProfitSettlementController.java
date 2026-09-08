package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Settlement;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 门店后台 — 297分红结算 */
@Controller
@RequestMapping("/merchant/profit-settlements")
public class MerchantProfitSettlementController {

    private final SettlementRepository settlementRepo;

    public MerchantProfitSettlementController(SettlementRepository settlementRepo) {
        this.settlementRepo = settlementRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("settlements", storeId != null ? settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "297分红结算");
        return "profit-settlements";
    }
}
