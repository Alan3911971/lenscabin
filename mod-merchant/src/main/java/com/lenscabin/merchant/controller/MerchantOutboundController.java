package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 出库管理 */
@Controller
@RequestMapping("/merchant/inventory/outbounds")
public class MerchantOutboundController {

    private final OutboundOrderRepository outboundRepo;

    public MerchantOutboundController(OutboundOrderRepository outboundRepo) {
        this.outboundRepo = outboundRepo;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String outboundType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<OutboundOrder> list = storeId != null ? outboundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        if (outboundType != null && !outboundType.isEmpty()) {
            list = list.stream().filter(o -> outboundType.equals(o.getOutboundType())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o -> (o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)) ||
                    (o.getRelatedOrderNo() != null && o.getRelatedOrderNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }

        model.addAttribute("orders", list);
        model.addAttribute("outboundType", outboundType);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "出库管理");
        return "outbounds";
    }
}
