package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Stocktake;
import com.lenscabin.common.repository.StocktakeRepository;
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

    public MerchantStocktakeController(StocktakeRepository stocktakeRepo) {
        this.stocktakeRepo = stocktakeRepo;
    }

    @GetMapping("")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Stocktake> list = storeId != null ? stocktakeRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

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
        model.addAttribute("pageTitle", "库存盘点");
        return "stocktakes";
    }

    @GetMapping("/create")
    public String create(Model model) {
        model.addAttribute("stocktake", new Stocktake());
        model.addAttribute("pageTitle", "新建盘点单");
        return "stocktake-form";
    }

    @PostMapping("/save")
    public String save(@RequestParam String stocktakeType,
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
        s.setStaffName(username);
        s.setNotes(notes);
        stocktakeRepo.save(s);

        ra.addFlashAttribute("success", "盘点单已创建");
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
            s.setItems(items);
            if (notes != null) s.setNotes(notes);
            s.setCompletedAt(java.time.LocalDateTime.now());
            stocktakeRepo.save(s);
        });
        ra.addFlashAttribute("success", "盘点已完成");
        return "redirect:/merchant/inventory/stocktakes";
    }
}
