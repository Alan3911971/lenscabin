package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 入库管理 */
@Controller
@RequestMapping("/merchant/inventory/inbounds")
public class MerchantInboundController {

    private final InboundOrderRepository inboundRepo;
    private final StoreStaffRepository staffRepo;
    private final MerchantProductRepository productRepo;
    private final ObjectMapper objectMapper;
    private final com.lenscabin.merchant.config.MerchantStoreScope storeScope;

    public MerchantInboundController(InboundOrderRepository inboundRepo,
                                     StoreStaffRepository staffRepo,
                                     MerchantProductRepository productRepo,
                                     ObjectMapper objectMapper,
                                     com.lenscabin.merchant.config.MerchantStoreScope storeScope) {
        this.inboundRepo = inboundRepo;
        this.staffRepo = staffRepo;
        this.productRepo = productRepo;
        this.objectMapper = objectMapper;
        this.storeScope = storeScope;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String inboundType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 2026-12-26（LC-INV-MENU-1226）：商家管理员看全部门店，门店只看本店。
        // 注意用 scopeStoreId() 判定范围，不能改 session.storeId —— 写路径要靠它落 store_id。
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        List<InboundOrder> all = scopeId != null
                ? inboundRepo.findByStoreIdOrderByCreatedAtDesc(scopeId)
                : inboundRepo.findAllByOrderByCreatedAtDesc();
        List<InboundOrder> list = all;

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

        // 指标卡统计口径：全量入库单（筛选之前），不随筛选条件变化
        long totalCount = all.size();
        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long approvedCount = all.stream().filter(o -> "APPROVED".equals(o.getStatus())).count();
        long rejectedCount = all.stream().filter(o -> "REJECTED".equals(o.getStatus())).count();
        int totalQty = all.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();

        model.addAttribute("orders", list);
        model.addAttribute("inboundType", inboundType);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        // 2026-12-26（LC-INV-MENU-1226）：商家视角显示门店列
        model.addAttribute("viewAllStores", scopeId == null);
        model.addAttribute("storeNames", storeScope.namesOf(
                all.stream().map(InboundOrder::getStoreId).collect(Collectors.toList())));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("入库单总数", totalCount),
                ListStats.stat("待审核", pendingCount, "warn"),
                ListStats.stat("已入库", approvedCount, "ok"),
                ListStats.stat("已驳回", rejectedCount, "danger"),
                ListStats.stat("入库总数量", totalQty + " 件", "accent")
        ));
        model.addAttribute("pageTitle", "入库管理");
        return "inbounds";
    }

    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 获取员工列表
        List<StoreStaff> staffList = storeId != null
                ? staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        model.addAttribute("staffList", staffList);
        model.addAttribute("pageTitle", "新增入库");
        return "inbound-create";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) String supplierName,
                       @RequestParam(required = false) String purchaser,
                       @RequestParam(required = false) String inboundDate,
                       @RequestParam(required = false) String inboundType,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        InboundOrder o = new InboundOrder();
        o.setStoreId(storeId);
        // 自动生成订单号
        String orderNo = "RK" + System.currentTimeMillis();
        o.setOrderNo(orderNo);
        o.setSupplierName(supplierName);
        o.setCreatedBy(purchaser);
        o.setInboundType(inboundType != null && !inboundType.isEmpty() ? inboundType : "PURCHASE");
        o.setStatus("PENDING");
        o.setItemsJson(itemsJson);
        o.setRemark(remark);
        o.setCreatedAt(LocalDateTime.now());
        inboundRepo.save(o);
        ra.addFlashAttribute("success", "入库单已创建：" + orderNo);
        return "redirect:/merchant/inventory/inbounds";
    }

    @PostMapping("/complete/{id}")
    public String complete(@PathVariable Long id, RedirectAttributes ra) {
        InboundOrder o = inboundRepo.findById(id).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "入库单不存在");
            return "redirect:/merchant/inventory/inbounds";
        }
        if (!"PENDING".equals(o.getStatus())) {
            ra.addFlashAttribute("error", "入库单状态不是待审批，无法完成");
            return "redirect:/merchant/inventory/inbounds";
        }
        try {
            // 解析入库商品列表
            List<Map<String, Object>> items = objectMapper.readValue(o.getItemsJson(), 
                objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
            
            int totalQty = 0;
            BigDecimal totalAmount = BigDecimal.ZERO;
            
            // 更新每个商品的库存
            for (Map<String, Object> item : items) {
                // 支持两种字段格式：productId/qty 和 id/quantity
                Long productId = item.get("productId") != null ? 
                    Long.valueOf(item.get("productId").toString()) :
                    (item.get("id") != null ? Long.valueOf(item.get("id").toString()) : null);
                int qty = item.get("qty") != null ? 
                    Integer.parseInt(item.get("qty").toString()) :
                    (item.get("quantity") != null ? Integer.parseInt(item.get("quantity").toString()) : 0);
                BigDecimal price = item.get("price") != null ? 
                    new BigDecimal(item.get("price").toString()) : BigDecimal.ZERO;
                
                if (productId != null && qty > 0) {
                    MerchantProduct product = productRepo.findById(productId).orElse(null);
                    if (product != null) {
                        int currentStock = product.getStock() != null ? product.getStock() : 0;
                        product.setStock(currentStock + qty);
                        productRepo.save(product);
                    }
                    
                    totalQty += qty;
                    totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
                }
            }
            
            // 更新入库单状态
            o.setStatus("APPROVED");
            o.setTotalQty(totalQty);
            o.setTotalAmount(totalAmount);
            o.setApprovedBy(MerchantSessionUtils.currentUsername());
            o.setApprovedAt(LocalDateTime.now());
            inboundRepo.save(o);
            
            ra.addFlashAttribute("success", "入库单已完成，共入库" + totalQty + "件商品");
        } catch (Exception e) {
            ra.addFlashAttribute("error", "完成入库失败：" + e.getMessage());
        }
        return "redirect:/merchant/inventory/inbounds";
    }
}
