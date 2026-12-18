package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.GuideReportService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Map;

/**
 * 门店后台 — 导购业绩报表（2026-08-06 reasonix 接线孤儿模板）
 */
@Controller
@RequestMapping("/admin/store/guide-report")
public class StoreGuideReportController {

    private final GuideReportService reportService;

    public StoreGuideReportController(GuideReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping({"", "/"})
    public String dashboard(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        Map<String, Object> data = reportService.getOverview(storeId);
        model.addAllAttributes(data);
        BigDecimal totalSales = data.get("totalSales") instanceof BigDecimal
                ? (BigDecimal) data.get("totalSales") : BigDecimal.ZERO;
        BigDecimal conversionRate = data.get("tryonConversionRate") instanceof BigDecimal
                ? (BigDecimal) data.get("tryonConversionRate") : BigDecimal.ZERO;
        int totalOrders = data.get("totalOrders") instanceof Number ? ((Number) data.get("totalOrders")).intValue() : 0;
        int tryonOrders = data.get("tryonOrders") instanceof Number ? ((Number) data.get("tryonOrders")).intValue() : 0;
        int walkinOrders = data.get("walkinOrders") instanceof Number ? ((Number) data.get("walkinOrders")).intValue() : 0;
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总销售额", "¥" + totalSales.setScale(2, RoundingMode.HALF_UP), "ok"),
                ListStats.stat("总订单数", totalOrders, "accent"),
                ListStats.stat("试戴转化订单", tryonOrders, "warn"),
                ListStats.stat("直接到店", walkinOrders),
                ListStats.stat("试戴转化率", conversionRate + "%", "accent")
        ));
        model.addAttribute("pageTitle", "导购业绩报表");
        return "admin/store/guide-report/dashboard";
    }

    @GetMapping("/detail/{guideId}")
    public String detail(@PathVariable Long guideId, Model model) {
        Map<String, Object> data = reportService.getGuideDetail(guideId);
        model.addAllAttributes(data);
        model.addAttribute("pageTitle", "导购业绩详情");
        return "admin/store/guide-report/detail";
    }

    @GetMapping("/tryon-stats")
    public String tryonStats(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        Map<String, Object> data = reportService.getTryonStats(storeId);
        model.addAllAttributes(data);
        model.addAttribute("pageTitle", "试戴统计");
        return "admin/store/guide-report/tryon-stats";
    }
}
