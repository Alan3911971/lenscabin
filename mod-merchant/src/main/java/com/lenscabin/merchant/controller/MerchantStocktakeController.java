package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Stocktake;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.StocktakeRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 库存盘点管理 */
@Controller
@RequestMapping("/merchant/inventory/stocktakes")
public class MerchantStocktakeController {

    private final StocktakeRepository stocktakeRepo;
    private final StoreStaffRepository staffRepo;
    private final MerchantProductRepository productRepo;
    private final com.lenscabin.merchant.config.MerchantStoreScope storeScope;

    public MerchantStocktakeController(StocktakeRepository stocktakeRepo,
                                        StoreStaffRepository staffRepo,
                                        MerchantProductRepository productRepo,
                                        com.lenscabin.merchant.config.MerchantStoreScope storeScope) {
        this.stocktakeRepo = stocktakeRepo;
        this.staffRepo = staffRepo;
        this.productRepo = productRepo;
        this.storeScope = storeScope;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 指标卡口径：全量盘点单（按门店），在状态/关键字筛选之前先留住全量
        // 2026-12-26（LC-INV-MENU-1226）：商家管理员看全部门店，门店只看本店
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        List<Stocktake> allStocktakes = scopeId != null
                ? stocktakeRepo.findByStoreIdOrderByCreatedAtDesc(scopeId)
                : stocktakeRepo.findAllByOrderByCreatedAtDesc();
        List<Stocktake> list = allStocktakes;

        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o ->
                (o.getStocktakeNo() != null && o.getStocktakeNo().toLowerCase().contains(kw)) ||
                (o.getStaffName() != null && o.getStaffName().toLowerCase().contains(kw))
            ).collect(Collectors.toList());
        }

        model.addAttribute("stocktakes", list);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        // 2026-12-26（LC-INV-MENU-1226）：商家视角显示门店列
        model.addAttribute("viewAllStores", scopeId == null);
        model.addAttribute("storeNames", storeScope.namesOf(
                allStocktakes.stream().map(Stocktake::getStoreId).collect(Collectors.toList())));
        // 指标卡（2026-12-17 列表页标准块）：全量口径，不受下方筛选影响
        long draft = allStocktakes.stream().filter(s -> "DRAFT".equals(s.getStatus())).count();
        long doing = allStocktakes.stream().filter(s -> "IN_PROGRESS".equals(s.getStatus())).count();
        long done = allStocktakes.stream().filter(s -> "COMPLETED".equals(s.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("盘点单总数", allStocktakes.size()),
                ListStats.stat("草稿", draft, "warn"),
                ListStats.stat("盘点中", doing, "accent"),
                ListStats.stat("已完成", done, "ok")
        ));
        model.addAttribute("pageTitle", "库存盘点");
        return "stocktakes";
    }

    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        // 获取员工列表
        List<StoreStaff> staffList = storeId != null
                ? staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        model.addAttribute("staffList", staffList);
        model.addAttribute("stocktake", new Stocktake());
        model.addAttribute("pageTitle", "新建盘点单");
        return "stocktake-form";
    }

    /** 获取指定仓库的所有商品库存（用于盘点） */
    @GetMapping("/api/products")
    @ResponseBody
    public List<Map<String, Object>> getProductsForStocktake() {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = factoryId != null
                ? productRepo.findByFactoryId(factoryId)
                : List.of();
        List<Map<String, Object>> result = new ArrayList<>();
        for (MerchantProduct p : products) {
            Map<String, Object> map = new HashMap<>();
            map.put("id", p.getId());
            map.put("name", p.getName());
            map.put("productCode", p.getProductCode());
            map.put("mainImage", p.getMainImage());
            map.put("currentStock", p.getStock() != null ? p.getStock() : 0);
            map.put("actualStock", p.getStock() != null ? p.getStock() : 0);
            result.add(map);
        }
        return result;
    }

    @PostMapping("/save")
    public String save(@RequestParam String stocktakeType,
                       @RequestParam(required = false) String staffName,
                       @RequestParam(required = false) String stocktakeTime,
                       @RequestParam(required = false) String items,
                       @RequestParam(required = false) String notes,
                       org.springframework.web.servlet.mvc.support.RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Long userId = MerchantSessionUtils.currentUserId();
        String username = MerchantSessionUtils.currentUsername();

        Stocktake s = new Stocktake();
        s.setStoreId(storeId != null ? storeId : 0L);
        s.setStocktakeNo("STK" + System.currentTimeMillis());
        s.setStocktakeType(stocktakeType);
        s.setStatus("DRAFT");
        s.setStaffId(userId);
        s.setStaffName(staffName != null && !staffName.isEmpty() ? staffName : username);
        s.setItems(items);
        s.setNotes(notes);
        stocktakeRepo.save(s);

        ra.addFlashAttribute("success", "盘点单已创建：" + s.getStocktakeNo());
        return "redirect:/merchant/inventory/stocktakes";
    }

    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Stocktake s = stocktakeRepo.findById(id).orElse(null);
        model.addAttribute("stocktake", s);
        model.addAttribute("pageTitle", "盘点详情");
        return "stocktake-detail";
    }

    @PostMapping("/{id}/start")
    public String start(@PathVariable Long id, org.springframework.web.servlet.mvc.support.RedirectAttributes ra) {
        stocktakeRepo.findById(id).ifPresent(s -> {
            s.setStatus("IN_PROGRESS");
            stocktakeRepo.save(s);
        });
        ra.addFlashAttribute("success", "盘点已开始");
        return "redirect:/merchant/inventory/stocktakes/" + id;
    }

    @PostMapping("/{id}/complete")
    public String complete(@PathVariable Long id,
                           @RequestParam(required = false) String items,
                           @RequestParam(required = false) String notes,
                           org.springframework.web.servlet.mvc.support.RedirectAttributes ra) {
        stocktakeRepo.findById(id).ifPresent(s -> {
            s.setStatus("COMPLETED");
            if (items != null) s.setItems(items);
            if (notes != null) s.setNotes(notes);
            s.setCompletedAt(java.time.LocalDateTime.now());
            stocktakeRepo.save(s);

            // 变更当前库存
            try {
                com.fasterxml.jackson.databind.JsonNode itemNodes = new com.fasterxml.jackson.databind.ObjectMapper().readTree(items);
                for (com.fasterxml.jackson.databind.JsonNode item : itemNodes) {
                    Long productId = item.has("productId") ? item.get("productId").asLong() : null;
                    int actualQty = item.has("actualQty") ? item.get("actualQty").asInt(0) : 0;
                    if (productId != null) {
                        productRepo.findById(productId).ifPresent(p -> {
                            p.setStock(actualQty);
                            productRepo.save(p);
                        });
                    }
                }
            } catch (Exception e) {
                // 忽略库存更新错误
            }
        });
        ra.addFlashAttribute("success", "盘点已完成，库存已更新");
        return "redirect:/merchant/inventory/stocktakes";
    }
}
