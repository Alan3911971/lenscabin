package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 出库管理 */
@Controller
@RequestMapping("/merchant/inventory/outbounds")
public class MerchantOutboundController {

    private final OutboundOrderRepository outboundRepo;
    private final StoreStaffRepository staffRepo;
    private final com.lenscabin.merchant.config.MerchantStoreScope storeScope;

    public MerchantOutboundController(OutboundOrderRepository outboundRepo,
                                      StoreStaffRepository staffRepo,
                                      com.lenscabin.merchant.config.MerchantStoreScope storeScope) {
        this.outboundRepo = outboundRepo;
        this.staffRepo = staffRepo;
        this.storeScope = storeScope;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String outboundType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 2026-12-26（LC-INV-MENU-1226）：商家管理员看全部门店，门店只看本店
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        List<OutboundOrder> all = scopeId != null
                ? outboundRepo.findByStoreIdOrderByCreatedAtDesc(scopeId)
                : outboundRepo.findAllByOrderByCreatedAtDesc();
        List<OutboundOrder> list = all;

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

        // 指标卡统计口径：全量出库单（筛选之前），不随筛选条件变化
        long totalCount = all.size();
        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long approvedCount = all.stream().filter(o -> "APPROVED".equals(o.getStatus())).count();
        long cancelledCount = all.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        int totalQty = all.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();

        model.addAttribute("orders", list);
        model.addAttribute("outboundType", outboundType);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        // 2026-12-26（LC-INV-MENU-1226）：商家视角显示门店列
        model.addAttribute("viewAllStores", scopeId == null);
        model.addAttribute("storeNames", storeScope.namesOf(
                all.stream().map(OutboundOrder::getStoreId).collect(Collectors.toList())));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("出库单总数", totalCount),
                ListStats.stat("待审核", pendingCount, "warn"),
                ListStats.stat("已出库", approvedCount, "ok"),
                ListStats.stat("已取消", cancelledCount),
                ListStats.stat("出库总数量", totalQty + " 件", "accent")
        ));
        model.addAttribute("pageTitle", "出库管理");
        return "outbounds";
    }

    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 获取员工列表
        List<StoreStaff> staffList = storeId != null
                ? staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        model.addAttribute("staffList", staffList);
        model.addAttribute("pageTitle", "新增出库");
        return "outbound-create";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) String recipient,
                       @RequestParam(required = false) String outboundDate,
                       @RequestParam(required = false) String outboundType,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        OutboundOrder o = new OutboundOrder();
        o.setStoreId(storeId);
        // 自动生成订单号
        String orderNo = "CK" + System.currentTimeMillis();
        o.setOrderNo(orderNo);
        o.setOutboundType(outboundType != null && !outboundType.isEmpty() ? outboundType : "SALE");
        o.setCreatedBy(recipient);
        o.setStatus("PENDING");
        o.setItemsJson(itemsJson);
        o.setRemark(remark);
        o.setCreatedAt(LocalDateTime.now());
        // 计算总数量和总金额
        try {
            if (itemsJson != null && !itemsJson.isEmpty()) {
                com.fasterxml.jackson.databind.JsonNode items = new com.fasterxml.jackson.databind.ObjectMapper().readTree(itemsJson);
                int totalQty = 0;
                BigDecimal totalAmount = BigDecimal.ZERO;
                for (com.fasterxml.jackson.databind.JsonNode item : items) {
                    int qty = item.has("quantity") ? item.get("quantity").asInt(1) : 1;
                    BigDecimal price = item.has("price") ? BigDecimal.valueOf(item.get("price").asDouble(0)) : BigDecimal.ZERO;
                    totalQty += qty;
                    totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
                }
                o.setTotalQty(totalQty);
                o.setTotalAmount(totalAmount);
            }
        } catch (Exception e) {
            // 忽略解析错误
        }
        outboundRepo.save(o);
        ra.addFlashAttribute("success", "出库单已创建：" + orderNo);
        return "redirect:/merchant/inventory/outbounds";
    }
}
