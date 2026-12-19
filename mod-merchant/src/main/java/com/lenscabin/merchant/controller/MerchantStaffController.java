package com.lenscabin.merchant.controller;

import com.lenscabin.merchant.config.MerchantRoles;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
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
                // createdAt 可能为 NULL（历史导入的员工），直接 compareTo 会 NPE 让整页 500，
                // 这里把 NULL 统一排到末尾，按创建时间倒序
                .sorted((a, b) -> {
                    java.time.LocalDateTime x = a.getCreatedAt();
                    java.time.LocalDateTime y = b.getCreatedAt();
                    if (x == null && y == null) return 0;
                    if (x == null) return 1;
                    if (y == null) return -1;
                    return y.compareTo(x);
                })
                .collect(java.util.stream.Collectors.toList());
        } else {
            // 2026-12-02：母店（SELF）管本商家所有门店的员工，含个人开的二级分店；
            // 二级分店自己仍只列本店员工。
            Store mine = currentStoreId != null ? storeRepo.findById(currentStoreId).orElse(null) : null;
            boolean master = com.lenscabin.merchant.config.MerchantScope.isMasterStore(storeRepo, mine);
            if (master && mine.getFactoryId() != null) {
                java.util.Set<Long> storeIds = storeRepo.findByFactoryId(mine.getFactoryId()).stream()
                        .map(Store::getId).collect(Collectors.toSet());
                staffList = repo.findAll().stream()
                        .filter(s -> s.getStoreId() != null && storeIds.contains(s.getStoreId()))
                        .sorted((a, b) -> {
                            java.time.LocalDateTime x = a.getCreatedAt();
                            java.time.LocalDateTime y = b.getCreatedAt();
                            if (x == null && y == null) return 0;
                            if (x == null) return 1;
                            if (y == null) return -1;
                            return y.compareTo(x);
                        })
                        .collect(Collectors.toList());
            } else {
                staffList = repo.findByStoreIdOrderByCreatedAtDesc(currentStoreId);
            }
        }
        // 指标卡统计口径：当前可见范围（本店/本商家）全量员工，先统计再按 keyword/role/status 筛选
        int totalStaff = staffList.size();
        long activeStaff = staffList.stream().filter(s -> "ACTIVE".equals(s.getStatus())).count();
        long disabledStaff = totalStaff - activeStaff;
        long managers = staffList.stream().filter(s -> "OWNER".equals(s.getRole()) || "MANAGER".equals(s.getRole())).count();
        long opticians = staffList.stream().filter(s -> "OPTICIAN".equals(s.getRole())).count();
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
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("员工总数", totalStaff),
                ListStats.stat("启用中", activeStaff, "ok"),
                ListStats.stat("已禁用", disabledStaff, "warn"),
                ListStats.stat("店长/店主", managers, "accent"),
                ListStats.stat("验光师", opticians)
        ));
        model.addAttribute("role", role);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("storeNames", storeNames);
        model.addAttribute("allStores", allStores);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(userRole));
        // 角色中文名：页面上直接取，缺了就会掉出英文原值（店主以前就是这么变成裸 "OWNER" 的）
        java.util.Map<String, String> roleNames = new java.util.LinkedHashMap<>();
        roleNames.put("OWNER", "店主");
        roleNames.put("MANAGER", "店长");
        roleNames.put("STORE_ADMIN", "门店管理员");
        roleNames.put("OPTICIAN", "验光师");
        roleNames.put("GUIDE", "导购");
        roleNames.put("STAFF", "店员");
        roleNames.put("FACTORY_ADMIN", "工厂管理员");
        model.addAttribute("staffRoleNames", roleNames);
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
        // 提交地址由后端给（2026-10-18）：模板里做三元拼装过两次都不work
        // —— 链接表达式不能放三元里（th:action 会成 null），
        // 两个并列 form 又会被 HTML 解析器吞掉一个。少在模板里做条件拼装。
        model.addAttribute("formAction", "/merchant/staff/save");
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
        // 2026-12-02 越权防护：二级分店不能给别家店建员工（表单里的 storeId 可伪造）
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, targetStoreId)) {
            ra.addFlashAttribute("error", "无权在该门店创建员工");
            return "redirect:/merchant/stores";
        }
        staff.setStoreId(targetStoreId);

        /* 2026-11-13 QA 返工（role 白名单）：本入口 role 经 @ModelAttribute 表单绑定进实体，
           与 update/{id} 同一风险面——不设闸等于留一条「POST 造 FACTORY_ADMIN」的后门，
           会把 update 处刚堵的口子整个绕开。与 update 共用 MerchantRoles.STORE_ROLES。 */
        if (!MerchantRoles.STORE_ROLES.contains(staff.getRole())) {
            ra.addFlashAttribute("error", "该角色不允许由此入口创建");
            return "redirect:/merchant/stores";
        }

        if (repo.findByUsernameAndStoreId(staff.getUsername(), targetStoreId).isPresent()) {
            ra.addFlashAttribute("error", "用户名已存在");
            return "redirect:/merchant/stores";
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
        return "redirect:/merchant/stores";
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
        if (staff == null) return "redirect:/merchant/stores";
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, staff.getStoreId())) {
            return "redirect:/merchant/stores";
        }
        if (!canTouchOwner(staff)) {
            return "redirect:/merchant/stores";
        }
        model.addAttribute("staff", staff);
        model.addAttribute("formAction", "/merchant/staff/update/" + id);
        model.addAttribute("pageTitle", "编辑门店员工");
        return "staff-form";
    }

    @PostMapping("/update/{id}")
    public String update(@PathVariable Long id,
                         @RequestParam(required = false) String username,
                         @RequestParam String realName,
                         @RequestParam String phone,
                         @RequestParam String role,
                         @RequestParam String status,
                         @RequestParam(required = false) String plainPassword,
                         RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        String userRole = MerchantSessionUtils.currentRole();
        if (staff == null || !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, staff.getStoreId())) {
            ra.addFlashAttribute("error", "员工不存在");
            return "redirect:/merchant/stores";
        }
        if (!canTouchOwner(staff)) {
            ra.addFlashAttribute("error", "店主账号只能由总部/工厂管理员处理");
            return "redirect:/merchant/stores";
        }

        String oldUsername = staff.getUsername();

        // ---- 登录账号可改（2026-10-18 新增，之前这里连 username 参数都不收）----
        //
        // 为什么要防重：lc_store_staff.username **没有唯一索引**（只有 PRIMARY），
        // 数据库不会拦重复账号。而登录走的是 repo.findByUsername(username)（全局查），
        // 一旦两个员工同名，登录时会取到其中不确定的那一个 —— 变成"用别人的账号登录上了"。
        // 所以必须在这里自己拦。
        //
        // 注意口径：创建时校验用的是 findByUsernameAndStoreId（只管同店），
        // 而登录是全局查 —— 两者宽窄不一致。所以这里按**登录的实际口径**判重，
        // 宁可多拦一次，也不要出现同名账号导致登录串号。
        //
        // ★ 2026-10-19 补格式校验：原来只判重、不校验格式，全靠前端 input 的 pattern 拦。
        // 但 pattern 被绕过（curl/改代码）时脏数据就进库了 —— 比如带空格的账号，
        // 登录时要手打那个空格，极易登不上。所以后端必须自己兜一道。
        // 下限 2 位：生产库里已经有2 位的账号（li），不能因为校验把它堵死。
        if (username != null && !username.trim().isEmpty()
                && !username.trim().equals(oldUsername)) {
            String newName = username.trim();
            if (!newName.matches("^[A-Za-z0-9_.-]{2,50}$")) {
                ra.addFlashAttribute("error", "登录账号「" + newName + "」格式不对："
                        + "需2-50 位，只能用字母、数字、下划线、点、短横线，且不能有空格");
                return "redirect:/merchant/staff/edit/" + id;
            }
            Optional<StoreStaff> conflict = repo.findByUsername(newName);
            if (conflict.isPresent() && !conflict.get().getId().equals(id)) {
                ra.addFlashAttribute("error", "登录账号「" + newName + "」已被其他员工占用，请换一个");
                return "redirect:/merchant/staff/edit/" + id;
            }
            staff.setUsername(newName);
        }

        /* 2026-11-13 QA 返工（role 白名单）：role 直接来自请求参数，原守卫只有「FACTORY_ADMIN 或本店」，
           店长可把本店员工改成 role=FACTORY_ADMIN——身份判定已完全信任 session merchantRole
           （resolvePcStore 一族），等于凭空造出绕过门店归属的特权账号。只放门店员工角色。
           2026-12-02：店主（OWNER）这一档不在白名单里，但编辑店主本人必须是允许的
           （否则改个密码就会撞 403 或者被降级）。放行条件严格限定为「原来就是 OWNER、提交的还是 OWNER」，
           即角色原样保留，不能借编辑入口造新店主，也不能把店主降成店长。 */
        boolean keepOwner = "OWNER".equals(staff.getRole()) && "OWNER".equals(role);
        if (!MerchantRoles.STORE_ROLES.contains(role) && !keepOwner) {
            ra.addFlashAttribute("error", "该角色不允许由此入口修改");
            return "redirect:/merchant/staff/edit/" + id;
        }

        staff.setRealName(realName);
        staff.setPhone(phone);
        staff.setRole(role);
        staff.setStatus(status);
        // 记住密码是否真被改了：回执里要如实说，填了空密码不能算"改过"
        boolean pwdChanged = plainPassword != null && !plainPassword.trim().isEmpty();
        if (pwdChanged) {
            staff.setPassword(passwordEncoder.encode(plainPassword.trim()));
            staff.setMustChangePassword(true);
        }
        repo.save(staff);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "staff.update",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null,
                "staff", String.valueOf(id), (int) 0,
                // 改过账号要留痕：不然事后查"这单谁经手的"会对不上登录名
                "{\"oldUsername\":\"" + oldUsername + "\",\"username\":\"" + staff.getUsername()
                        + "\",\"role\":\"" + staff.getRole() + "\"}");
        // 回执要说清**两件事各改没改**（2026-10-19）。
        // 原来只提账号改了，用户同时改了密码却看不到反馈，
        // 就会怀疑"到底存没存上" —— 报不准比报错更让人不放心。
        List<String> changes = new ArrayList<>();
        if (oldUsername != null && !oldUsername.equals(staff.getUsername())) {
            changes.add("登录账号：「" + oldUsername + "」→「" + staff.getUsername() + "」");
        }
        if (pwdChanged) changes.add("密码：已重置（员工下次登录须改密码）");
        String msg = changes.isEmpty()
                ? "员工信息已更新（账号和密码均未改动）"
                : "员工信息已更新 —— " + String.join("；", changes);
        ra.addFlashAttribute("success", msg);
        return "redirect:/merchant/stores";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff == null || !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, staff.getStoreId())) {
            ra.addFlashAttribute("error", "员工不存在");
            return "redirect:/merchant/stores";
        }
        // 店主不能从这里停用：停了这家店就没人能登录后台
        if (!canTouchOwner(staff)) {
            ra.addFlashAttribute("error", "店主账号只能由总部/工厂管理员处理");
            return "redirect:/merchant/stores";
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
        return "redirect:/merchant/stores";
    }

    @PostMapping("/reset-password/{id}")
    public String resetPassword(@PathVariable Long id, RedirectAttributes ra) {
        StoreStaff staff = repo.findById(id).orElse(null);
        if (staff != null && com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, staff.getStoreId()) && canTouchOwner(staff)) {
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
        return "redirect:/merchant/stores";
    }

    /**
     * 店主账号只由总部/工厂管理员管。
     * <p>店长能看见店主这一行，但不能编辑、重置密码或停用 —— 否则店长把店主密码一改，
     * 这家店的最高权限就换人了。这里挡的是「同店即可操作」这个过宽的旧守卫。</p>
     */
    private boolean canTouchOwner(StoreStaff target) {
        if (target == null || !"OWNER".equals(target.getRole())) return true;
        String me = MerchantSessionUtils.currentRole();
        // 总部/工厂管理员：能管所有店主
        if ("FACTORY_ADMIN".equals(me)) return true;
        // 2026-12-02：母店（SELF）能管二级分店的店主账号 —— 865 要管 866 这类店
        if (com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, target.getStoreId())) {
            Long myStoreId = MerchantSessionUtils.currentStoreId();
            if (myStoreId != null && !myStoreId.equals(target.getStoreId())) return true;
        }
        // 店主本人：能改自己的账号和密码（否则「店主管理」等于只能看不能动）
        Long myId = MerchantSessionUtils.currentUserId();
        return "OWNER".equals(me) && myId != null && myId.equals(target.getId());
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