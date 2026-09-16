package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.StoreRepository;
import java.util.HashMap;
import java.util.Map;
import java.util.stream.Collectors;
import com.lenscabin.common.audit.AuditLogger;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/**
 * 商家后台 — 门店员工管理（门店店长/管理员授权）
 * <p>2026-08-04 从 mod-admin 迁移：
 * 1) 路径 /admin/store/staff → /merchant/staff
 * 2) SessionUtils.currentStoreId → MerchantSessionUtils（且商家后台必须有 storeId）
 * 3) 模块归属由 SAAS 改为 MERCHANT</p>
 */
@Controller
@RequestMapping("/merchant/staff")
public class MerchantStaffController {

    private final StoreStaffRepository repo;
    private final StoreRepository storeRepo;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MerchantStaffController(StoreStaffRepository repo, StoreRepository storeRepo) {
        this.repo = repo;
        this.storeRepo = storeRepo;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String role,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        String userRole = MerchantSessionUtils.currentRole();
        // 权限: FACTORY_ADMIN 管全部门店, MANAGER 管本店
        Long currentStoreId = getCurrentStoreId();
        java.util.List<StoreStaff> staffList;
        if ("FACTORY_ADMIN".equals(userRole)) {
            staffList = repo.findAll().stream()
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .collect(java.util.stream.Collectors.toList());
        } else {
            staffList = repo.findByStoreIdOrderByCreatedAtDesc(currentStoreId);
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            staffList = staffList.stream()
                .filter(s -> (s.getUsername() != null && s.getUsername().toLowerCase().contains(kw)) ||
                             (s.getRealName() != null && s.getRealName().toLowerCase().contains(kw)))
                .collect(java.util.stream.Collectors.toList());
        }
        if (role != null && !role.isEmpty()) {
            staffList = staffList.stream().filter(s -> role.equals(s.getRole())).collect(java.util.stream.Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            staffList = staffList.stream().filter(s -> status.equals(s.getStatus())).collect(java.util.stream.Collectors.toList());
        }
        Map<Long, String> storeNames = new HashMap<>();
        for (StoreStaff s : staffList) {
            if (s.getStoreId() != null && !storeNames.containsKey(s.getStoreId())) {
                storeRepo.findById(s.getStoreId()).ifPresent(st -> storeNames.put(st.getId(), st.getStoreName()));
            }
        }
        java.util.List<Store> allStores = storeRepo.findAll();
        model.addAttribute("staffList", staffList);
        model.addAttribute("role", role);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("storeNames", storeNames);
        model.addAttribute("allStores", allStores);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(userRole));
        model.addAttribute("pageTitle", "员工管理");
        return "staff-list";
    }

    @GetMapping("/create")
    public String createForm(@RequestParam(required = false) Long storeId, Model model) {
        String userRole = MerchantSessionUtils.currentRole();
        if (!"FACTORY_ADMIN".equals(userRole) && !"MANAGER".equals(userRole)) {
            return "redirect:/merchant/board/fullscreen";
        }
        StoreStaff staff = new StoreStaff();
        // 从 /merchant/stores 列表点授权店长过来: ?storeId=X 自动预填门店 + 角色 MANAGER
        if (storeId != null) {
            staff.setStoreId(storeId);
            staff.setRole("MANAGER");
            model.addAttribute("preselectStoreId", storeId);
        }
        model.addAttribute("staff", staff);
        model.addAttribute("pageTitle", storeId != null ? "授权门店店长" : "添加门店员工");
        return "staff-form";
    }

    @PostMapping("/save")
    public String save(@ModelAttribute StoreStaff staff,
                       @RequestParam(required = false) String plainPassword,
                       @RequestParam(required = false) Long storeId,  // 从 /merchant/stores 列表点授权店长过来时锁定门店
                       RedirectAttributes ra) {
        Long sessionStoreId = getCurrentStoreId();
        // 表单传 storeId 优先（从门店列表授权店长场景），否则用 session 的 storeId（FACTORY_ADMIN 也是当前值）
        Long targetStoreId = (storeId != null && storeId > 0) ? storeId : sessionStoreId;
        staff.setStoreId(targetStoreId);

        if (repo.findByUsernameAndStoreId(staff.getUsername(), targetStoreId).isPresent()) {
            ra.addFlashAttribute("error", "用户名已存在");
            return "redirect:/merchant/staff";
        }

        boolean isNew = staff.getId() == null;
        String plainPwd;
        if (plainPassword != null && !plainPassword.isEmpty()) {
            plainPwd = plainPassword;
        } else if (isNew) {
            plainPwd = generateRandomPassword(10);
        } else {
            plainPwd = null;
        }
        if (plainPwd != null) {
            staff.setPassword(passwordEncoder.encode(plainPwd));
        }
        if (staff.getStatus() == null) staff.setStatus("ACTIVE");
        if (isNew) staff.setMustChangePassword(true);
        repo.save(staff);

        String action = isNew ? "staff.create" : "staff.update";
        AuditLogger.audit(AuditLogger.Module.MERCHANT, action,
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null,
                "staff", String.valueOf(staff.getId()),
                (int) 0,
                "{\"username\":\"" + staff.getUsername() + "\",\"role\":\"" + staff.getRole() + "\",\"storeId\":\"" + targetStoreId + "\"}");

        String msg = isNew
                ? "员工" + staff.getRealName() + "创建成功！初始密码：" + plainPwd + "（请安全转交）"
                : "员工" + staff.getRealName() + "更新成功";
        ra.addFlashAttribute("success", msg);
        return "redirect:/merchant/staff";
    }

    private String generateRandomPassword(int len) {
        String chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model) {
        StoreStaff staff = repo.findById(id).orElse(null);
        String userRole = MerchantSessionUtils.currentRole();
        if (staff == null) return "redirect:/merchant/staff";
        if (!"FACTORY_ADMIN".equals(userRole) && !staff.getStoreId().equals(getCurrentStoreId())) {
            return "redirect:/merchant/staff";
        }
        model.addAttribute("staff", staff);
        model.addAttribute("pageTitle", "编辑门店员工");
        return "staff-form";
    }

    @PostMapping("/update/{id}")
    public String update(@PathVariable Long id,
                         @RequestParam String realName,
                         @RequestParam String phone,
                         @RequestParam String role,
                         @RequestParam String status,
                         @RequestParam(required = false) String plainPassword,
                         RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        String userRole = MerchantSessionUtils.currentRole();
        if (staff == null || (!"FACTORY_ADMIN".equals(userRole) && !staff.getStoreId().equals(getCurrentStoreId()))) {
            ra.addFlashAttribute("error", "员工不存在");
            return "redirect:/merchant/staff";
        }
        staff.setRealName(realName);
        staff.setPhone(phone);
        staff.setRole(role);
        staff.setStatus(status);
        if (plainPassword != null && !plainPassword.isEmpty()) {
            staff.setPassword(passwordEncoder.encode(plainPassword));
            staff.setMustChangePassword(true);
        }
        repo.save(staff);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "staff.update",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null,
                "staff", String.valueOf(id), (int) 0, null);
        ra.addFlashAttribute("success", "员工信息已更新");
        return "redirect:/merchant/staff";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff == null) {
            ra.addFlashAttribute("error", "员工不存在");
            return "redirect:/merchant/staff";
        }
        // 有业务数据的员工仅禁用不物理删除
        staff.setStatus("DISABLED");
        repo.save(staff);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "staff.disable",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null,
                "staff", String.valueOf(id), (int) 0,
                "{\"username\":\"" + staff.getUsername() + "\",\"action\":\"disable\"}");
        ra.addFlashAttribute("success", "已有业务数据的员工已禁用（不支持物理删除）");
        return "redirect:/merchant/staff";
    }

    @PostMapping("/reset-password/{id}")
    public String resetPassword(@PathVariable Long id, RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff != null && staff.getStoreId().equals(getCurrentStoreId())) {
            String newPwd = generateRandomPassword(10);
            staff.setPassword(passwordEncoder.encode(newPwd));
            staff.setMustChangePassword(true);
            repo.save(staff);
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "staff.reset_password",
                    MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                    AuditLogger.Result.SUCCESS, null,
                    "staff", String.valueOf(id), (int) 0, null);
            ra.addFlashAttribute("success", "密码已重置：" + newPwd + "（请安全转交）");
        }
        return "redirect:/merchant/staff";
    }

    /**
     * 从 session 取 storeId；商家后台登录必须有 storeId。
     * FACTORY_ADMIN 也可访问（storeId 为当前会话值）。
     */
    private Long getCurrentStoreId() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object sid = session.getAttribute("storeId");
                if (sid instanceof Long) return (Long) sid;
            }
        }
        return null;
    }
}