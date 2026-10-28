package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.admin.config.AdminAuthInterceptor;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.saas.service.StorePermissionService;
import org.springframework.stereotype.Controller;
import com.lenscabin.common.audit.AuditLogger;
import com.lenscabin.common.audit.LoginFailCheckService;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.TextStyle;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/admin")
public class AdminHomeController {

    private final SiteRepository siteRepository;
    private final ProductRepository productRepository;
    private final UserRepository userRepository;
    private final StoreRepository storeRepository;
    private final FactoryRepository factoryRepository;
    private final StoreStaffRepository staffRepository;
    private final QuotaConsumptionRepository consumptionRepo;
    private final QuotaPurchaseRepository purchaseRepo;
    private final StorePermissionService permissionService;
    private final BCryptPasswordEncoder passwordEncoder;
    private final LoginFailCheckService loginFailCheckService;
    private final com.lenscabin.common.repository.UserRepository auditUserRepository;
    private final SpectacleOrderRepository orderRepository;
    private final StoreFrameInventoryRepository storeFrameInventoryRepository;
    private final com.lenscabin.saas.service.VolcAccountService volcAccountService;

    public AdminHomeController(SiteRepository siteRepository,
                               ProductRepository productRepository,
                               SpectacleOrderRepository orderRepository,
                               UserRepository userRepository,
                               StoreRepository storeRepository,
                               FactoryRepository factoryRepository,
                               StoreStaffRepository staffRepository,
                               QuotaConsumptionRepository consumptionRepo,
                               QuotaPurchaseRepository purchaseRepo,
                               StorePermissionService permissionService,
                               StoreFrameInventoryRepository storeFrameInventoryRepository,
                               LoginFailCheckService loginFailCheckService,
                               com.lenscabin.common.repository.UserRepository auditUserRepository,
                               com.lenscabin.saas.service.VolcAccountService volcAccountService) {
        this.siteRepository = siteRepository;
        this.productRepository = productRepository;
        this.orderRepository = orderRepository;
        this.userRepository = userRepository;
        this.storeRepository = storeRepository;
        this.factoryRepository = factoryRepository;
        this.staffRepository = staffRepository;
        this.consumptionRepo = consumptionRepo;
        this.purchaseRepo = purchaseRepo;
        this.permissionService = permissionService;
        this.storeFrameInventoryRepository = storeFrameInventoryRepository;
        this.passwordEncoder = new BCryptPasswordEncoder();
        this.loginFailCheckService = loginFailCheckService;
        this.auditUserRepository = auditUserRepository;
        this.volcAccountService = volcAccountService;
    }

    @GetMapping({"/", "/dashboard"})
    public String dashboard(Model model, jakarta.servlet.http.HttpServletRequest request) {
        SessionUser user = SessionUtils.currentUser();
        String role = user != null ? user.getRole() : "SAAS_ADMIN";
        // saas 域名强制软件公司视图（SAAS_ADMIN 仅 saas.lenscabin.com）
        String host = request.getHeader("Host");
        if (host != null && (host.toLowerCase().contains("saas") || "lenscabin.com".equals(host) || "www.lenscabin.com".equals(host))) {
            role = "SAAS_ADMIN";
        }
        model.addAttribute("dashboardRole", role);

        if ("SAAS_ADMIN".equals(role)) {
            // ===== SaaS 管理员：全局总览 =====
            long totalFactories = factoryRepository.count();
            long totalStores = storeRepository.count();
            long totalProducts = productRepository.count();
            long totalOrders = orderRepository.count();
            long totalUsers = userRepository.count();
            BigDecimal totalRevenue = BigDecimal.ZERO;
            for (SpectacleOrder o : orderRepository.findAll()) {
                if (o.getTotalAmount() != null) totalRevenue = totalRevenue.add(o.getTotalAmount());
            }
            model.addAttribute("dashboardType", "saas");
            model.addAttribute("totalFactories", totalFactories);
            model.addAttribute("totalStores", totalStores);
            model.addAttribute("totalProducts", totalProducts);
            model.addAttribute("totalOrders", totalOrders);
            model.addAttribute("totalUsers", totalUsers);
            model.addAttribute("totalRevenue", totalRevenue);

            // 图表数据（2026-10-28 补）：模板 dashboard.html 内联裸引用这些变量，
            // 之前从未塞值 -> [[${tryonUsed}]] 输出空 -> 整个 script 语法崩、图表全废
            List<String> monthLabels = new ArrayList<>();
            List<Long> monthOrderCounts = new ArrayList<>();
            java.time.YearMonth cur = java.time.YearMonth.now();
            for (int i = 5; i >= 0; i--) {
                java.time.YearMonth ym = cur.minusMonths(i);
                monthLabels.add(ym.format(java.time.format.DateTimeFormatter.ofPattern("yyyy-MM")));
                final java.time.YearMonth fy = ym;
                long cnt = orderRepository.findAll().stream()
                        .filter(o -> o.getCreatedAt() != null
                                && java.time.YearMonth.from(o.getCreatedAt().toLocalDate()).equals(fy))
                        .count();
                monthOrderCounts.add(cnt);
            }
            long tryonUsed = 0;
            long modelUsed = 0;
            for (QuotaConsumption c : consumptionRepo.findAll()) {
                if ("TRYON".equals(c.getQuotaType())) tryonUsed++;
                else if ("MODEL".equals(c.getQuotaType())) modelUsed++;
            }
            model.addAttribute("monthLabels", monthLabels);
            model.addAttribute("monthOrders", monthOrderCounts);
            model.addAttribute("tryonUsed", tryonUsed);
            model.addAttribute("modelUsed", modelUsed);

            List<Map<String, Object>> factoryList = new ArrayList<>();
            for (Factory f : factoryRepository.findAll()) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("id", f.getId()); item.put("factoryName", f.getFactoryName());
                item.put("contactPerson", f.getContactPerson()); item.put("phone", f.getPhone());
                item.put("level", f.getLevel()); item.put("status", f.getStatus());
                item.put("storeCount", storeRepository.findByFactoryId(f.getId()).size());
                factoryList.add(item);
            }
            model.addAttribute("factories", factoryList);

        } else if ("FACTORY_ADMIN".equals(role)) {
            // ===== 商家管理：管理自己的门店 =====
            Long factoryId = user.getFactoryId();
            Factory factory = factoryRepository.findById(factoryId).orElse(null);
            List<Store> stores = storeRepository.findByFactoryId(factoryId);
            model.addAttribute("dashboardType", "merchant");
            model.addAttribute("factory", factory);
            model.addAttribute("stores", stores);
            model.addAttribute("storeCount", stores.size());
            long totalOrders = 0;
            BigDecimal totalRevenue = BigDecimal.ZERO;
            for (Store s : stores) {
                List<SpectacleOrder> storeOrders = orderRepository.findByStoreIdOrderByCreatedAtDesc(s.getId());
                totalOrders += storeOrders.size();
                for (SpectacleOrder o : storeOrders) {
                    if (o.getTotalAmount() != null) totalRevenue = totalRevenue.add(o.getTotalAmount());
                }
            }
            model.addAttribute("totalOrders", totalOrders);
            model.addAttribute("totalRevenue", totalRevenue);
            int totalInventory = 0;
            for (Store s : stores) {
                totalInventory += storeFrameInventoryRepository.findByStoreId(s.getId()).stream()
                    .mapToInt(inv -> inv.getQuantity() != null ? inv.getQuantity() : 0).sum();
            }
            model.addAttribute("totalInventory", totalInventory);

        } else {
            // ===== 门店管理：管理本店 =====
            Long storeId = user.getStoreId();
            Store store = storeRepository.findById(storeId).orElse(null);
            model.addAttribute("dashboardType", "store");
            model.addAttribute("store", store);
            // 本店数据
            List<SpectacleOrder> storeOrders = orderRepository.findByStoreIdOrderByCreatedAtDesc(storeId);
            model.addAttribute("orders", storeOrders);
            model.addAttribute("orderCount", storeOrders.size());
            BigDecimal storeRevenue = BigDecimal.ZERO;
            for (SpectacleOrder o : storeOrders) {
                if (o.getTotalAmount() != null) storeRevenue = storeRevenue.add(o.getTotalAmount());
            }
            model.addAttribute("storeRevenue", storeRevenue);
            // 本店库存
            int storeInventory = storeFrameInventoryRepository.findByStoreId(storeId).stream()
                .mapToInt(inv -> inv.getQuantity() != null ? inv.getQuantity() : 0).sum();
            model.addAttribute("storeInventory", storeInventory);
        }

        return "admin/dashboard";
    }

    @GetMapping("/login")
    public String loginPage() { return "admin/login"; }

    @PostMapping("/login")
    public String login(@RequestParam String username, @RequestParam String password,
                        jakarta.servlet.http.HttpSession session, jakarta.servlet.http.HttpServletRequest request,
                        Model model) {
        String ip = request.getHeader("X-Forwarded-For");
        if (ip == null || ip.isEmpty()) ip = request.getHeader("X-Real-IP");
        if (ip == null || ip.isEmpty()) ip = request.getRemoteAddr();
        long startMs = System.currentTimeMillis();
        if (loginFailCheckService.isLockedByUsername(username)) {
            long rem = loginFailCheckService.getLockRemainingMinutes(username);
            AuditLogger.audit(AuditLogger.Module.SAAS, "user.login", null, username,
                    AuditLogger.Result.FAIL, "账号已锁定剩余" + rem + "分钟",
                    null, null, (int)(System.currentTimeMillis()-startMs), null);
            model.addAttribute("error", "登录失败次数过多，账号已锁定，请" + rem + "分钟后重试");
            return "admin/login";
        }
        String host = request.getHeader("Host");
        // 2026-08-04 兼容测试环境: lingdie.com 也视为 SaaS 后台入口
        boolean isSaas = host != null && (host.startsWith("saas.") || host.startsWith("www.saas.") || host.startsWith("lingdie.") || "lenscabin.com".equals(host) || "www.lenscabin.com".equals(host) || host.equals("lingdie.com") || host.startsWith("lingdie.com:"));

        if (isSaas) {
            // ===== 软件公司后台(saas.lenscabin.com)：走 SAAS_ADMIN =====
            Optional<User> adminOpt = userRepository.findByUsernameAndRole(username, "SAAS_ADMIN");
            if (adminOpt.isPresent()) {
                User admin = adminOpt.get();
                if ("ACTIVE".equals(admin.getStatus()) && passwordEncoder.matches(password, admin.getPassword())) {
                    SessionUser su = SessionUser.of(admin.getId(), admin.getUsername(), "SAAS_ADMIN", null, null);
                    su.setRealName(admin.getUsername());
                    session.setAttribute(AdminAuthInterceptor.SESSION_KEY, su);
                    AuditLogger.audit(AuditLogger.Module.SAAS, "user.login", admin.getId(), admin.getUsername(),
                    AuditLogger.Result.SUCCESS, null, "user", String.valueOf(admin.getId()),
                    (int)(System.currentTimeMillis()-startMs), null);
                    loginFailCheckService.clearFail(username, ip);
                    return "redirect:/admin/dashboard";
                }
            }
        } else {
            // ===== 商家后台(域名指向的 /admin 路径)：按域名+SiteUser 认证 =====
            String domain = host != null ? host.split(":")[0].toLowerCase() : "";
            // 也尝试去掉 www. 前缀
            String domainBare = domain.startsWith("www.") ? domain.substring(4) : domain;
            Optional<Site> siteOpt = siteRepository.findByDomain(domain);
            if (!siteOpt.isPresent()) siteOpt = siteRepository.findByDomain(domainBare);
            if (siteOpt.isPresent()) {
                Site site = siteOpt.get();
                Optional<User> siteUserOpt = userRepository.findBySiteIdAndUsername(site.getId(), username);
                if (siteUserOpt.isPresent()) {
                    User u = siteUserOpt.get();
                    if ("ACTIVE".equals(u.getStatus()) && passwordEncoder.matches(password, u.getPassword())) {
                        SessionUser su = SessionUser.of(u.getId(), u.getUsername(), "FACTORY_ADMIN", site.getFactoryId(), null);
                        su.setRealName(u.getUsername());
                        session.setAttribute("siteId", site.getId());
                        session.setAttribute(AdminAuthInterceptor.SESSION_KEY, su);
                        AuditLogger.audit(AuditLogger.Module.SAAS, "user.login", u.getId(), u.getUsername(),
                            AuditLogger.Result.SUCCESS, null, "user", String.valueOf(u.getId()),
                            (int)(System.currentTimeMillis()-startMs), "role=FACTORY_ADMIN");
                            loginFailCheckService.clearFail(username, ip);
                            return "redirect:/admin/dashboard";
                    }
                }
                // 2026-08-06 reasonix: 商家管理员(FACTORY_ADMIN)可用自己的商家账号登录本商家门店域名后台
                if (site.getFactoryId() != null) {
                    Optional<User> adminOpt = userRepository.findByUsernameAndRole(username, "FACTORY_ADMIN");
                    if (adminOpt.isPresent()) {
                        User u = adminOpt.get();
                        Long userFactoryId = siteRepository.findById(u.getSiteId()).map(Site::getFactoryId).orElse(null);
                        if ("ACTIVE".equals(u.getStatus()) && userFactoryId != null
                                && userFactoryId.equals(site.getFactoryId())
                                && passwordEncoder.matches(password, u.getPassword())) {
                            Long storeId = site.getStoreId() != null ? site.getStoreId() : 0L;
                            SessionUser su = SessionUser.of(u.getId(), u.getUsername(), "FACTORY_ADMIN", site.getFactoryId(), storeId);
                            su.setRealName(u.getUsername());
                            session.setAttribute("siteId", site.getId());
                            session.setAttribute(AdminAuthInterceptor.SESSION_KEY, su);
                            AuditLogger.audit(AuditLogger.Module.SAAS, "user.login", u.getId(), u.getUsername(),
                                AuditLogger.Result.SUCCESS, null, "user", String.valueOf(u.getId()),
                                (int)(System.currentTimeMillis()-startMs), "role=FACTORY_ADMIN via store domain");
                            loginFailCheckService.clearFail(username, ip);
                            return "redirect:/admin/store/report";
                        }
                    }
                }
            }
        }

        List<StoreStaff> staffList = staffRepository.findAll();
        for (StoreStaff staff : staffList) {
            if (staff.getUsername().equals(username) && "ACTIVE".equals(staff.getStatus())
                    && passwordEncoder.matches(password, staff.getPassword())) {
                Store store = storeRepository.findById(staff.getStoreId()).orElse(null);
                Long factoryId = store != null ? store.getFactoryId() : null;
                SessionUser su = SessionUser.of(staff.getId(), staff.getUsername(), staff.getRole(),
                        factoryId, staff.getStoreId());
                su.setRealName(staff.getRealName());
                List<String> perms = permissionService.getRolePermissions(staff.getStoreId(), staff.getRole());
                su.setPermissions(perms);
                session.setAttribute(AdminAuthInterceptor.SESSION_KEY, su);
                AuditLogger.audit(AuditLogger.Module.SAAS, "user.login", staff.getId(), staff.getUsername(),
                        AuditLogger.Result.SUCCESS, null, "user", String.valueOf(staff.getId()),
                        (int)(System.currentTimeMillis()-startMs), "role=" + staff.getRole());
                loginFailCheckService.clearFail(username, ip);
                return "redirect:/admin/store/report";
            }
        }
        boolean locked = loginFailCheckService.recordFail("SAAS", username, ip);
        String reason = locked ? "密码错误，账号已锁定30分钟" : "用户名或密码错误";
        AuditLogger.audit(AuditLogger.Module.SAAS, "user.login", null, username,
                AuditLogger.Result.FAIL, reason, null, null,
                (int)(System.currentTimeMillis()-startMs), null);
        model.addAttribute("error", reason);
        return "admin/login";
    }

    @GetMapping("/logout")
    public String logout(jakarta.servlet.http.HttpSession session, jakarta.servlet.http.HttpServletRequest request) {
        Object su = session.getAttribute(AdminAuthInterceptor.SESSION_KEY);
        Long uid = null;
        String uname = null;
        if (su instanceof SessionUser) {
            uid = ((SessionUser) su).getUserId();
            uname = ((SessionUser) su).getUsername();
        }
        session.removeAttribute(AdminAuthInterceptor.SESSION_KEY);
        AuditLogger.audit(AuditLogger.Module.SAAS, "user.logout", uid, uname,
                AuditLogger.Result.SUCCESS, null, null, null, null, null);
        return "redirect:/admin/login";
    }

    /**
     * 测试接口：触发火山账号余额查询（不需要登录，用于调试签名问题）
     */
    @GetMapping("/admin.admin.test-balance")
    @ResponseBody
    public String testVolcBalance() {
        try {
            System.out.println("=== 测试接口：开始触发火山账号余额查询 ===");
            volcAccountService.refreshAllBalances();
            System.out.println("=== 测试接口：火山账号余额查询完成 ===");
            return "火山账号余额查询已触发，请查看日志";
        } catch (Exception e) {
            System.out.println("=== 测试接口：火山账号余额查询失败 ===");
            e.printStackTrace();
            return "火山账号余额查询失败：" + e.getMessage();
        }
    }
}
