package com.lenscabin.merchant.controller;

import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.GuideReportService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Map;

/** 门店后台 — 导购业绩报表 */
@Controller
@RequestMapping("/merchant/guide-report")
public class MerchantGuideReportController {

    private final GuideReportService reportService;

    public MerchantGuideReportController(GuideReportService reportService) {
        this.reportService = reportService;
    }

    @GetMapping({"", "/"})
    public String dashboard(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Map<String, Object> data = reportService.getOverview(storeId);
        model.addAllAttributes(data);
        // 指标卡统计口径（2026-12-17 列表页标准块）：直接复用 reportService 的全店聚合，
        // 本页本来就没有筛选，所以口径=全量。
        Object guideRows = data.get("guides");
        int guideCount = (guideRows instanceof List) ? ((List<?>) guideRows).size() : 0;
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("总销售额", "¥" + ListStats.nz(data.get("totalSales"), "0"), "accent"),
                ListStats.stat("总订单", ListStats.nz(data.get("totalOrders"), "0")),
                ListStats.stat("试戴转化订单", ListStats.nz(data.get("tryonOrders"), "0"), "ok"),
                ListStats.stat("自然进店", ListStats.nz(data.get("walkinOrders"), "0")),
                ListStats.stat("试戴转化率", ListStats.nz(data.get("tryonConversionRate"), "0") + "%", "warn"),
                ListStats.stat("导购人数", guideCount)
        ));
        model.addAttribute("pageTitle", "导购业绩报表");
        return "guide-report";
    }
}
