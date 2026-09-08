package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.GuideReportService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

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
        model.addAttribute("pageTitle", "导购业绩报表");
        return "guide-report";
    }
}
