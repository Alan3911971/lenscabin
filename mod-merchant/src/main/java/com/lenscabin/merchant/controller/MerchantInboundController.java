package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 入库管理 */
@Controller
@RequestMapping("/merchant/inventory/inbounds")
public class MerchantInboundController {

    private final InboundOrderRepository inboundRepo;

    public MerchantInboundController(InboundOrderRepository inboundRepo) {
        this.inboundRepo = inboundRepo;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String inboundType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<InboundOrder> list = storeId != null ? inboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        if (inboundType != null && !inboundType.isEmpty()) {
            list = list.stream().filter(o -> inboundType.equals(o.getInboundType())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o -> o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)).collect(Collectors.toList());
        }

        model.addAttribute("orders", list);
        model.addAttribute("inboundType", inboundType);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "入库管理");
        return "inbounds";
    }
}
