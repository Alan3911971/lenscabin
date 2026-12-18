package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.WechatPayConfig;
import com.lenscabin.saas.service.WechatPayConfigService;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * SaaS后台微信支付配置Controller
 */
@Controller
@RequestMapping("/admin/wechat-pay")
public class AdminWechatPayConfigController {
    private final WechatPayConfigService configService;

    public AdminWechatPayConfigController(WechatPayConfigService configService) {
        this.configService = configService;
    }

    @GetMapping
    public String index(Model model) {
        List<WechatPayConfig> configs = configService.findAll();
        model.addAttribute("configs", configs);
        // 指标卡：口径为全量微信支付配置
        long enabled = 0;
        long certReady = 0;
        for (WechatPayConfig c : configs) {
            if (Boolean.TRUE.equals(c.getEnabled())) enabled++;
            if (c.getApiCert() != null && !c.getApiCert().trim().isEmpty()) certReady++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("配置总数", configs.size()),
                ListStats.stat("已启用", enabled, "ok"),
                ListStats.stat("已禁用", configs.size() - enabled, "warn"),
                ListStats.stat("已配置证书", certReady, "accent")
        ));
        model.addAttribute("pageTitle", "微信支付配置");
        return "admin/wechat-pay-config";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("config", new WechatPayConfig());
        model.addAttribute("pageTitle", "新增微信支付配置");
        return "admin/wechat-pay-config-form";
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model) {
        WechatPayConfig config = configService.findById(id)
                .orElseThrow(() -> new RuntimeException("微信支付配置不存在"));
        model.addAttribute("config", config);
        model.addAttribute("pageTitle", "编辑微信支付配置");
        return "admin/wechat-pay-config-form";
    }

    @PostMapping("/save")
    public String save(@ModelAttribute WechatPayConfig config, RedirectAttributes ra) {
        if (config.getId() == null) {
            configService.save(config);
            ra.addFlashAttribute("success", "微信支付配置创建成功");
        } else {
            configService.update(config.getId(), config);
            ra.addFlashAttribute("success", "微信支付配置更新成功");
        }
        return "redirect:/admin/wechat-pay";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        configService.delete(id);
        ra.addFlashAttribute("success", "微信支付配置删除成功");
        return "redirect:/admin/wechat-pay";
    }

    @PostMapping("/enable/{id}")
    public String enable(@PathVariable Long id, RedirectAttributes ra) {
        configService.setEnabled(id, true);
        ra.addFlashAttribute("success", "微信支付配置已启用");
        return "redirect:/admin/wechat-pay";
    }

    @PostMapping("/disable/{id}")
    public String disable(@PathVariable Long id, RedirectAttributes ra) {
        configService.setEnabled(id, false);
        ra.addFlashAttribute("success", "微信支付配置已禁用");
        return "redirect:/admin/wechat-pay";
    }
}
