package com.lenscabin.merchant.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 商家后台 - AI 页面路由（codex-d1 2026-10-16）
 * thymeleaf prefix = classpath:/templates/merchant/
 * 所以返回模板名 = templates/merchant/<return> => ai/brand/onboarding
 */
@Controller
@RequestMapping("/merchant/ai")
public class MerchantAiPageController {

    @GetMapping("/brand/onboarding")
    public String onboarding(Model model) {
        model.addAttribute("pageTitle", "品牌初始化向导 - AI 工作台");
        return "ai/brand/onboarding";
    }

    /**
     * 放行台（批量放行闸）页面路由，2026-10-31 新增。
     * 页面本身只读，数据全部由 /merchant/api/ai/release/queue 提供。
     */
    @GetMapping("/release")
    public String release(Model model) {
        model.addAttribute("pageTitle", "放行台 - AI 工作台");
        return "ai/release";
    }

    /** Agent 营销管理独立工作台（v9 从流水线 marketing 页签拆出，复用同一套营销接口） */
    @GetMapping("/marketing")
    public String marketing(Model model) {
        model.addAttribute("pageTitle", "Agent 营销管理 - AI 工作台");
        return "ai/marketing";
    }
}