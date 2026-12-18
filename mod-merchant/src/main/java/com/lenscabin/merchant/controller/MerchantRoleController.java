package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreRolePermission;
import com.lenscabin.common.repository.StoreRolePermissionRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 角色管理 / 店员权限 */
@Controller
@RequestMapping("/merchant/roles")
public class MerchantRoleController {

    private final StoreRolePermissionRepository permRepo;

    private static final String[] MODULES = {"商品管理", "订单管理", "库存管理", "营销活动", "财务管理", "导购管理", "客户管理", "系统设置"};

    public MerchantRoleController(StoreRolePermissionRepository permRepo) {
        this.permRepo = permRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(defaultValue = "MANAGER") String role, Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreRolePermission> perms = storeId != null ? permRepo.findByStoreIdAndRole(storeId, role) : List.of();
        java.util.Set<String> allowedModules = perms.stream()
                .filter(StoreRolePermission::isAllowed)
                .map(StoreRolePermission::getModuleKey)
                .collect(java.util.stream.Collectors.toSet());
        model.addAttribute("perms", perms);
        model.addAttribute("allowedModules", allowedModules);
        model.addAttribute("role", role);
        String[] roles = {"MANAGER", "STAFF", "OPTICIAN", "GUIDE"};
        model.addAttribute("roles", roles);
        model.addAttribute("modules", MODULES);
        model.addAttribute("pageTitle", "角色权限");
        // 指标卡（2026-12-17 列表页标准块）：口径为当前角色的全量权限模块
        // （allowedModules 来自整份权限表，不随页面筛选变化）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("可配置角色", roles.length),
                ListStats.stat("权限模块", MODULES.length),
                ListStats.stat("已授权模块", allowedModules.size(), "ok"),
                ListStats.stat("未授权模块", MODULES.length - allowedModules.size(), "warn")
        ));
        return "roles";
    }

    @PostMapping("/save")
    public String save(@RequestParam String role,
                       @RequestParam String moduleKey,
                       @RequestParam(defaultValue = "true") boolean allowed,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreRolePermission p = permRepo.findByStoreIdAndRoleAndModuleKey(storeId, role, moduleKey)
                .orElseGet(() -> {
                    StoreRolePermission np = new StoreRolePermission();
                    np.setStoreId(storeId);
                    np.setRole(role);
                    np.setModuleKey(moduleKey);
                    return np;
                });
        p.setAllowed(allowed);
        permRepo.save(p);
        ra.addFlashAttribute("success", "权限已保存：" + role + " - " + moduleKey);
        return "redirect:/merchant/roles?role=" + role;
    }
}
