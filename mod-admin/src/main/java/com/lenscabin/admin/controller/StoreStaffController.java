package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import com.lenscabin.common.audit.AuditLogger;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.List;
import jakarta.servlet.http.HttpSession;

@Controller
@RequestMapping("/admin/store/staff")
public class StoreStaffController {

    private final StoreStaffRepository repo;
    private final BCryptPasswordEncoder passwordEncoder;

    public StoreStaffController(StoreStaffRepository repo) {
        this.repo = repo;
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    @GetMapping
    public String list(@RequestParam(required = false) String role,
                       @RequestParam(required = false) String status,
                       Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<StoreStaff> all = repo.findByStoreIdOrderByCreatedAtDesc(storeId);
        long totalCount = all.size();
        long activeCount = all.stream().filter(s -> "ACTIVE".equals(s.getStatus())).count();
        long inactiveCount = totalCount - activeCount;
        List<StoreStaff> staffList = new ArrayList<>(all);
        if (role != null && !role.isEmpty()) {
            staffList.removeIf(s -> !role.equals(s.getRole()));
        }
        if (status != null && !status.isEmpty()) {
            staffList.removeIf(s -> !status.equals(s.getStatus()));
        }
        model.addAttribute("staffList", staffList);
        model.addAttribute("totalCount", totalCount);
        model.addAttribute("activeCount", activeCount);
        model.addAttribute("inactiveCount", inactiveCount);
        // 列表页标准块指标：口径为全量店员（role/status 筛选前）
        long opticianCount = all.stream().filter(s -> "OPTICIAN".equals(s.getRole())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("店员总数", totalCount, "accent"),
                ListStats.stat("启用", activeCount, "ok"),
                ListStats.stat("停用", inactiveCount, "warn"),
                ListStats.stat("验光师", opticianCount)));
        model.addAttribute("role", role);
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "店员管理");
        return "admin/store/staff-list";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("staff", new StoreStaff());
        model.addAttribute("pageTitle", "添加店员");
        return "admin/store/staff-form";
    }

    @PostMapping("/save")
    public String save(@ModelAttribute StoreStaff staff,
                       @RequestParam(required = false) String plainPassword,
                       RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        staff.setStoreId(storeId);

        // Check username uniqueness
        if (repo.findByUsernameAndStoreId(staff.getUsername(), storeId).isPresent()) {
            ra.addFlashAttribute("error", "用户名已存在");
            return "redirect:/admin/store/staff";
        }

        boolean isNew = staff.getId() == null;
        String plainPwd;
        if (plainPassword != null && !plainPassword.isEmpty()) {
            plainPwd = plainPassword;
        } else if (isNew) {
            // 改为随机密码，避免默认 123456 被爆破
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

        // 审计
        String action = isNew ? "staff.create" : "staff.update";
        AuditLogger.audit(AuditLogger.Module.SAAS, action,
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null,
                "staff", String.valueOf(staff.getId()),
                null,
                "{\"username\":\"" + staff.getUsername() + "\",\"role\":\""
                + staff.getRole() + "\",\"storeId\":\"" + storeId + "\"}");

        // 返回时附带首次密码（新建时）
        String msg = isNew
                ? "店员" + staff.getRealName() + "创建成功！初始密码：" + plainPwd + "（请安全转交）"
                : "店员" + staff.getRealName() + "更新成功";
        ra.addFlashAttribute("success", msg);
        return "redirect:/admin/store/staff";
    }

    /**
     * 生成随机密码（10 位）
     */
    private String generateRandomPassword(int len) {
        String chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff == null || !staff.getStoreId().equals(SessionUtils.currentStoreId())) {
            model.addAttribute("pageTitle", "店员管理");
            return "redirect:/admin/store/staff";
        }
        model.addAttribute("staff", staff);
        model.addAttribute("pageTitle", "编辑店员");
        return "admin/store/staff-form";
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
        if (staff == null || !staff.getStoreId().equals(SessionUtils.currentStoreId())) {
            ra.addFlashAttribute("error", "店员不存在");
            return "redirect:/admin/store/staff";
        }
        staff.setRealName(realName);
        staff.setPhone(phone);
        staff.setRole(role);
        staff.setStatus(status);
        if (plainPassword != null && !plainPassword.isEmpty()) {
            staff.setPassword(passwordEncoder.encode(plainPassword));
        }
        repo.save(staff);
        ra.addFlashAttribute("success", "店员信息已更新");
        return "redirect:/admin/store/staff";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff != null && staff.getStoreId().equals(SessionUtils.currentStoreId())) {
            String username = staff.getUsername();
            repo.deleteById(id);
            AuditLogger.audit(AuditLogger.Module.SAAS, "staff.delete",
                    SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                    AuditLogger.Result.SUCCESS, null,
                    "staff", String.valueOf(id),
                null, "{\"username\":\"" + username + "\"}");
            ra.addFlashAttribute("success", "店员已删除");
        }
        return "redirect:/admin/store/staff";
    }

    @GetMapping("/password")
    public String passwordForm(Model model) {
        model.addAttribute("pageTitle", "修改密码");
        return "admin/store/staff-password";
    }

    @PostMapping("/password")
    public String changePassword(@RequestParam String oldPassword,
                                  @RequestParam String newPassword,
                                  @RequestParam String confirmPassword,
                                  HttpSession session,
                                  RedirectAttributes ra) {
        var user = SessionUtils.currentUser();
        if (user == null || user.getUserId() == null) {
            ra.addFlashAttribute("error", "未登录");
            return "redirect:/admin/login";
        }
        var staff = repo.findById(user.getUserId()).orElse(null);
        if (staff == null) {
            ra.addFlashAttribute("error", "店员不存在");
            return "redirect:/admin/store/staff/password";
        }
        if (!passwordEncoder.matches(oldPassword, staff.getPassword())) {
            ra.addFlashAttribute("error", "原密码错误");
            return "redirect:/admin/store/staff/password";
        }
        if (!newPassword.equals(confirmPassword)) {
            ra.addFlashAttribute("error", "两次密码输入不一致");
            return "redirect:/admin/store/staff/password";
        }
        staff.setPassword(passwordEncoder.encode(newPassword));
        staff.setMustChangePassword(false);
        repo.save(staff);
        AuditLogger.audit(AuditLogger.Module.SAAS, "staff.password.change",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null,
                "staff", String.valueOf(staff.getId()),
                null, null);
        ra.addFlashAttribute("success", "密码修改成功");
        return "redirect:/admin/store/staff/password";
    }

    @PostMapping("/reset-password/{id}")
    public String resetPassword(@PathVariable Long id, RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff != null && staff.getStoreId().equals(SessionUtils.currentStoreId())) {
            staff.setPassword(passwordEncoder.encode("123456"));
            repo.save(staff);
            ra.addFlashAttribute("success", "密码已重置为 123456");
        }
        return "redirect:/admin/store/staff";
    }
}
