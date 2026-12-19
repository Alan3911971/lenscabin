package com.lenscabin.merchant.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 监控页面控制器
 * 功能：提供监控日志页面访问
 */
@Controller
@RequestMapping("/merchant")
public class MonitorPageController {

    /**
     * 监控日志页面
     */
    @GetMapping("/monitor")
    public String monitor(Model model) {
        model.addAttribute("pageTitle", "监控日志");
        return "monitor";
    }
}
