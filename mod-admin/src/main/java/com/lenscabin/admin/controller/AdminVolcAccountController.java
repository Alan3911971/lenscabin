package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.VolcAccount;
import com.lenscabin.saas.service.VolcAccountService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Optional;

/**
 * SaaS后台 - 火山引擎多账号配置管理
 */
@Controller
@RequestMapping("/admin/volc-accounts")
public class AdminVolcAccountController {

    private static final Logger log = LoggerFactory.getLogger(AdminVolcAccountController.class);

    private final VolcAccountService volcAccountService;

    public AdminVolcAccountController(VolcAccountService volcAccountService) {
        this.volcAccountService = volcAccountService;
    }

    /**
     * 账号列表页面
     */
    @GetMapping
    public String list(Model model) {
        // 自动刷新所有账号的余额
        try {
            volcAccountService.refreshAllBalances();
        } catch (Exception e) {
            log.error("自动刷新账号余额失败", e);
        }
        
        List<VolcAccount> accounts = volcAccountService.findAll();
        Optional<VolcAccount> activeAccount = volcAccountService.findActiveAccount();

        model.addAttribute("accounts", accounts);
        model.addAttribute("activeAccount", activeAccount.orElse(null));
        model.addAttribute("pageTitle", "火山账号配置");
        return "admin/volc-accounts";
    }

    /**
     * 新增账号页面
     */
    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("account", new VolcAccount());
        model.addAttribute("pageTitle", "新增火山账号");
        return "admin/volc-account-form";
    }

    /**
     * 编辑账号页面
     */
    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model, RedirectAttributes redirectAttributes) {
        Optional<VolcAccount> accountOpt = volcAccountService.findById(id);
        if (accountOpt.isEmpty()) {
            redirectAttributes.addFlashAttribute("error", "账号不存在");
            return "redirect:/admin/volc-accounts";
        }

        model.addAttribute("account", accountOpt.get());
        model.addAttribute("pageTitle", "编辑火山账号");
        return "admin/volc-account-form";
    }

    /**
     * 保存账号
     */
    @PostMapping("/save")
    public String save(@ModelAttribute VolcAccount account, RedirectAttributes redirectAttributes) {
        try {
            VolcAccount saved = volcAccountService.save(account);
            redirectAttributes.addFlashAttribute("success", "账号保存成功：" + saved.getAccountName());
        } catch (Exception e) {
            log.error("保存火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "保存失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 删除账号
     */
    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            volcAccountService.delete(id);
            redirectAttributes.addFlashAttribute("success", "账号删除成功");
        } catch (Exception e) {
            log.error("删除火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "删除失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 切换激活账号
     */
    @PostMapping("/switch/{id}")
    public String switchAccount(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            VolcAccount account = volcAccountService.switchAccount(id);
            redirectAttributes.addFlashAttribute("success", "账号切换成功，当前使用：" + account.getAccountName());
        } catch (Exception e) {
            log.error("切换火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "切换失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 启用账号
     */
    @PostMapping("/enable/{id}")
    public String enable(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            volcAccountService.updateStatus(id, "ACTIVE");
            redirectAttributes.addFlashAttribute("success", "账号已启用");
        } catch (Exception e) {
            log.error("启用火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "启用失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 禁用账号
     */
    @PostMapping("/disable/{id}")
    public String disable(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            volcAccountService.updateStatus(id, "DISABLED");
            redirectAttributes.addFlashAttribute("success", "账号已禁用");
        } catch (Exception e) {
            log.error("禁用火山账号失败", e);
            redirectAttributes.addFlashAttribute("error", "禁用失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 测试账号连接
     */
    @GetMapping("/test/{id}")
    @ResponseBody
    public String testConnection(@PathVariable Long id) {
        boolean success = volcAccountService.testConnection(id);
        return success ? "连接测试成功" : "连接测试失败";
    }

    /**
     * 刷新账号余额
     */
    @PostMapping("/refresh-balance/{id}")
    public String refreshBalance(@PathVariable Long id, RedirectAttributes redirectAttributes) {
        try {
            VolcAccount account = volcAccountService.refreshBalance(id);
            redirectAttributes.addFlashAttribute("success", "余额刷新成功：" + account.getAccountName() + "，余额：" + account.getBalance());
        } catch (Exception e) {
            log.error("刷新火山账号余额失败", e);
            redirectAttributes.addFlashAttribute("error", "余额刷新失败：" + e.getMessage());
        }
        return "redirect:/admin/volc-accounts";
    }

    /**
     * 测试接口：触发余额查询（不需要登录，用于调试）
     */
    @GetMapping("/admin.admin.test-balance")
    @ResponseBody
    public String testBalance() {
        try {
            log.info("测试接口：开始触发余额查询");
            volcAccountService.refreshAllBalances();
            log.info("测试接口：余额查询完成");
            return "余额查询已触发，请查看日志";
        } catch (Exception e) {
            log.error("测试接口：余额查询失败", e);
            return "余额查询失败：" + e.getMessage();
        }
    }
}
