package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantRoles;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.common.audit.AuditLogger;
import org.springframework.stereotype.Controller;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 商家后台 — 门店视角员工管理（2026-10-21 从 MerchantStoreController 拆分，P1 员工域）
 *
 * <p>原 1487 行巨类里的 /stores/{id}/staff-* 端点（门店店长/管理员在门店详情页、看板里创建/删除/重置员工）。
 * 与 {@code MerchantStaffController}（/merchant/staff，全店员工管理列表页）是两条不同入口，路径不同、并存。
 *
 * <p>类级映射 /merchant 与原巨类一致，方法路径 /stores/{id}/staff-* 保持不变，物理删除语义保持不变。
 */
@Controller
@RequestMapping("/merchant")
public class MerchantStoreStaffController {

    private final StoreStaffRepository staffRepository;
    private final StoreRepository storeRepo;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MerchantStoreStaffController(StoreStaffRepository staffRepository, StoreRepository storeRepo) {
        this.staffRepository = staffRepository;
        this.storeRepo = storeRepo;
    }

    /**
     * 门店员工控制台
     */
    @GetMapping("/stores/{id}/staff-console")
    public String staffConsole(@PathVariable Long id, Model model) {
        model.addAttribute("storeId", id);
        return "h5/store-staff-console";
    }

    /**
     * 门店店长/员工视角：创建本店员工（店员/验光师/导购），不允许创建 MANAGER 角色
     */
    @PostMapping("/stores/{id}/staff/save")
    public String saveStoreStaff(@PathVariable Long id,
                                 @RequestParam String username,
                                 @RequestParam String realName,
                                 @RequestParam(required = false) String phone,
                                 @RequestParam String role,
                                 @RequestParam(required = false) String plainPassword,
                                 @RequestParam(required = false) String status,
                                 RedirectAttributes ra) {
        String userRole = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        // 越权: 必须店长或商家管理员, 且 storeId 必须匹配
        if (!"FACTORY_ADMIN".equals(userRole) && !"MANAGER".equals(userRole)) {
            ra.addFlashAttribute("error", "无权操作");
            return "redirect:/merchant/stores/" + id;
        }
        if (!"FACTORY_ADMIN".equals(userRole) && !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            ra.addFlashAttribute("error", "无权操作其他门店");
            return "redirect:/merchant/stores/" + id;
        }
        // 店长无权创建其他店长
        if (!"FACTORY_ADMIN".equals(userRole) && "MANAGER".equals(role)) {
            ra.addFlashAttribute("error", "店长账号由商家管理员授权");
            return "redirect:/merchant/stores/" + id;
        }
        /* 2026-11-13 QA 返工（role 白名单）：原实现只挡了 MANAGER，FACTORY_ADMIN 等特权角色不挡，
           商家管理员身份被完全信任后可经此入口造任意特权账号绕过门店归属。
           白名单是下限：上面「非 FACTORY_ADMIN 不可传 MANAGER」的更严约束保留不动。 */
        if (!MerchantRoles.STORE_ROLES.contains(role)) {
            ra.addFlashAttribute("error", "该角色不允许由此入口创建");
            return "redirect:/merchant/stores/" + id;
        }
        if (staffRepository.findByUsernameAndStoreId(username, id).isPresent()) {
            ra.addFlashAttribute("error", "用户名已存在");
            return "redirect:/merchant/stores/" + id;
        }
        StoreStaff s = new StoreStaff();
        s.setStoreId(id);
        s.setUsername(username);
        s.setRealName(realName);
        s.setPhone(phone);
        s.setRole(role);
        s.setStatus(status == null ? "ACTIVE" : status);
        String pwd = (plainPassword != null && !plainPassword.isEmpty()) ? plainPassword : generateStoreStaffPwd();
        s.setPassword(passwordEncoder.encode(pwd));
        s.setMustChangePassword(true);
        staffRepository.save(s);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.staff.create",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "staff", String.valueOf(s.getId()), null,
                "{\"username\":\"" + username + "\",\"role\":\"" + role + "\",\"storeId\":\"" + id + "\"}");
        ra.addFlashAttribute("success", "员工 " + realName + " 创建成功！初始密码：" + pwd + "（请安全转交）");
        return "redirect:/merchant/stores/" + id;
    }

    @PostMapping("/stores/{id}/staff/delete/{staffId}")
    public String deleteStoreStaff(@PathVariable Long id, @PathVariable Long staffId, RedirectAttributes ra) {
        String userRole = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(userRole) && !"MANAGER".equals(userRole)) {
            ra.addFlashAttribute("error", "无权操作");
            return "redirect:/merchant/stores/" + id;
        }
        if (!"FACTORY_ADMIN".equals(userRole) && !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            ra.addFlashAttribute("error", "无权操作其他门店");
            return "redirect:/merchant/stores/" + id;
        }
        StoreStaff s = staffRepository.findById(staffId).orElse(null);
        if (s != null && id.equals(s.getStoreId())) {
            String uname = s.getUsername();
            staffRepository.deleteById(staffId);
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.staff.delete",
                    MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                    AuditLogger.Result.SUCCESS, null, "staff", String.valueOf(staffId), null,
                    "{\"username\":\"" + uname + "\"}");
            ra.addFlashAttribute("success", "员工已删除");
        }
        return "redirect:/merchant/stores/" + id;
    }

    @PostMapping("/stores/{id}/staff/reset-password/{staffId}")
    public String resetStoreStaffPwd(@PathVariable Long id, @PathVariable Long staffId, RedirectAttributes ra) {
        String userRole = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(userRole) && !"MANAGER".equals(userRole)) {
            ra.addFlashAttribute("error", "无权操作");
            return "redirect:/merchant/stores/" + id;
        }
        if (!"FACTORY_ADMIN".equals(userRole) && !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            ra.addFlashAttribute("error", "无权操作其他门店");
            return "redirect:/merchant/stores/" + id;
        }
        StoreStaff s = staffRepository.findById(staffId).orElse(null);
        if (s != null && id.equals(s.getStoreId())) {
            String newPwd = generateStoreStaffPwd();
            s.setPassword(passwordEncoder.encode(newPwd));
            s.setMustChangePassword(true);
            staffRepository.save(s);
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.staff.reset_password",
                    MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                    AuditLogger.Result.SUCCESS, null, "staff", String.valueOf(staffId), null, null);
            ra.addFlashAttribute("success", "密码已重置：" + newPwd + "（请安全转交）");
        }
        return "redirect:/merchant/stores/" + id;
    }

    private String generateStoreStaffPwd() {
        String chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }
}
