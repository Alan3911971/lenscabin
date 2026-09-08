package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Settlement;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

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
        return "settlements";
    }
}
