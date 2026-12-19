package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.saas.service.StorePermissionService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.Map;

/**
 * 门店后台 — 店员权限（2026-08-06 reasonix 接线 permissions.html）
 */
@Controller
@RequestMapping("/admin/store/permissions")
public class StorePermissionController {

    private final StorePermissionService permissionService;

    public StorePermissionController(StorePermissionService permissionService) {
        this.permissionService = permissionService;
    }

    private boolean isStoreManager() {
        String role = SessionUtils.currentRole();
        return "MANAGER".equals(role) || "FACTORY_ADMIN".equals(role);
    }

    @GetMapping({"", "/"})
    public String index(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        Map<String, java.util.List<String>> roles = new HashMap<>();
        for (String r : new String[]{"STAFF", "OPTICIAN", "GUIDE"}) {
            java.util.List<String> perms = permissionService.getRolePermissions(storeId, r);
            roles.put(r, perms == null ? new java.util.ArrayList<>() : perms);
        }
        java.util.List<ModuleItem> moduleList = new java.util.ArrayList<>();
        for (Map.Entry<String, String> e : StorePermissionService.MODULE_DEFS.entrySet()) {
            moduleList.add(new ModuleItem(e.getKey(), e.getValue()));
        }
        model.addAttribute("modules", moduleList);
        model.addAttribute("roles", roles);
        model.addAttribute("permHtmlStaff", buildPermHtml(roles.get("STAFF"), "staff"));
        model.addAttribute("permHtmlOptician", buildPermHtml(roles.get("OPTICIAN"), "optician"));
        model.addAttribute("pageTitle", "店员权限");
        return "admin/store/permissions";
    }

    /**
     * 直接生成权限勾选清单 HTML —— 该页模板环境不支持 th:each 迭代 model 集合，
     * 改用服务端渲染字符串（数据源为常量表，不含用户输入）。
     */
    private String buildPermHtml(java.util.List<String> granted, String prefix) {
        StringBuilder sb = new StringBuilder(2048);
        for (Map.Entry<String, String> e : StorePermissionService.MODULE_DEFS.entrySet()) {
            String key = e.getKey();
            String label = e.getValue();
            boolean checked = granted != null && granted.contains(key);
            String id = prefix + "_" + key;
            sb.append("<div class=\"pm-item\">")
              .append("<input class=\"form-check-input\" type=\"checkbox\" name=\"modules\" value=\"").append(key).append("\" id=\"").append(id).append("\"")
              .append(checked ? " checked" : "")
              .append(">")
              .append("<label for=\"").append(id).append("\">").append(label).append("</label>")
              .append("</div>");
        }
        return sb.toString();
    }

    @PostMapping("/save")
    public String save(@RequestParam String role,
                       @RequestParam(required = false) java.util.List<String> modules,
                       RedirectAttributes ra) {
        if (!isStoreManager()) {
            ra.addFlashAttribute("error", "仅店长可修改权限");
            return "redirect:/admin/store/permissions";
        }
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        Map<String, Boolean> perms = new HashMap<>();
        for (String key : StorePermissionService.MODULE_DEFS.keySet()) {
            perms.put(key, modules != null && modules.contains(key));
        }
        permissionService.updatePermissions(storeId, role, perms);
        ra.addFlashAttribute("success", role + " 权限已保存");
        return "redirect:/admin/store/permissions";
    }

    @PostMapping("/reset")
    public String reset(@RequestParam String role, RedirectAttributes ra) {
        if (!isStoreManager()) {
            ra.addFlashAttribute("error", "仅店长可重置权限");
            return "redirect:/admin/store/permissions";
        }
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        permissionService.resetToDefault(storeId, role);
        ra.addFlashAttribute("success", role + " 权限已恢复默认");
        return "redirect:/admin/store/permissions";
    }

    public static class ModuleItem {
        private final String key;
        private final String label;
        public ModuleItem(String key, String label) { this.key = key; this.label = label; }
        public String getKey() { return key; }
        public String getLabel() { return label; }
    }
}
