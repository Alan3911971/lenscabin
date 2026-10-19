package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.OrderSyncService;
import org.springframework.stereotype.Controller;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import com.lenscabin.common.audit.AuditLogger;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.util.*;
import java.time.LocalDateTime;
import java.util.stream.Collectors;
import org.springframework.ui.Model;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 商家后台 — 门店管理 + 财务 + 采购记录
 */
@Controller
@RequestMapping("/merchant")
public class MerchantStoreController {
    private static final Logger log = LoggerFactory.getLogger(MerchantStoreController.class);

    private final StoreRepository storeRepo;
    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final QuotaPurchaseRepository purchaseRepo;
    private final SiteRepository siteRepo;
    private final StoreFrameInventoryRepository invRepo;
    private final StoreInventoryLogRepository invLogRepo;
    private final StoreStaffRepository staffRepository;
    private final SpectacleOrderRepository orderRepo;
    private final TryonRecordRepository tryonRepo;
    private final UserRepository userRepo;
    private final StoreMemberRepository memberRepo;
    private final PaymentRecordRepository paymentRepo;
    private final AddressRepository addressRepo;
    private final CouponRecordRepository couponRecordRepo;
    private final PointsLogRepository pointsLogRepo;
    private final OrderSyncService orderSyncService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MerchantStoreController(StoreRepository storeRepo,
                                  WholesaleQuotaTryonRepository wTryonRepo,
                                  WholesaleQuotaModelRepository wModelRepo,
                                  StoreQuotaTryonRepository sTryonRepo,
                                  StoreQuotaModelRepository sModelRepo,
                                  QuotaConsumptionRepository consumptionRepo,
                                  QuotaPurchaseRepository purchaseRepo,
                                  SiteRepository siteRepo,
                                  StoreFrameInventoryRepository invRepo,
                                  StoreInventoryLogRepository invLogRepo,
                                  StoreStaffRepository staffRepository,
                                  SpectacleOrderRepository orderRepo,
                                  TryonRecordRepository tryonRepo,
                                  UserRepository userRepo,
                                  StoreMemberRepository memberRepo,
                                  PaymentRecordRepository paymentRepo,
                                  AddressRepository addressRepo,
                                  CouponRecordRepository couponRecordRepo,
                                  PointsLogRepository pointsLogRepo,
                                  OrderSyncService orderSyncService) {
        this.storeRepo = storeRepo;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.consumptionRepo = consumptionRepo;
        this.purchaseRepo = purchaseRepo;
        this.siteRepo = siteRepo;
        this.invRepo = invRepo;
        this.invLogRepo = invLogRepo;
        this.staffRepository = staffRepository;
        this.orderRepo = orderRepo;
        this.tryonRepo = tryonRepo;
        this.userRepo = userRepo;
        this.memberRepo = memberRepo;
        this.paymentRepo = paymentRepo;
        this.addressRepo = addressRepo;
        this.couponRecordRepo = couponRecordRepo;
        this.pointsLogRepo = pointsLogRepo;
        this.orderSyncService = orderSyncService;
    }

    // ─── 门店管理 ───

    @GetMapping("/stores")
    public String stores(@RequestParam(required = false) Integer page,
                         @RequestParam(required = false) String flowStatus,
                         @RequestParam(required = false) Long flowStoreId,
                         Model model, HttpServletRequest request) {
        model.addAttribute("serverPort", request.getServerPort());
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        List<Store> stores;
        try {
            // 口径（2026-10-18 修正）：店长只看**自己那一家**门店，不是同工厂的全部门店。
            // 原因：登录时 session 里其实**有** factoryId（员工表就带 factory 归属），
            // 所以按 factoryId 查会把同工厂别家店一起列出来 —— 那是工厂管理员的视野。
            // 合并页现在对店长开放了（见 MerchantWebConfig），这里必须按 storeId 收口。
            if (sessionStoreId != null && !"FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole())) {
                Store own = storeRepo.findById(sessionStoreId).orElse(null);
                stores = (own != null) ? List.of(own) : List.of();
            } else if (factoryId != null) {
                stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
            } else {
                stores = List.of();
            }
        } catch (Exception e) {
            log.warn("[stores] 查询门店失败 factoryId={} err={}", factoryId, e.getMessage());
            stores = List.of();
        }
        Map<Long, String> managerAccounts = new HashMap<>();
        for (Store store : stores) {
            staffRepository.findByStoreIdOrderByCreatedAtDesc(store.getId()).stream()
                    .filter(staff -> "MANAGER".equals(staff.getRole()))
                    .findFirst()
                    .ifPresent(staff -> managerAccounts.put(store.getId(), staff.getUsername()));
        }
        Map<Long, com.lenscabin.common.entity.Site> siteMap = new HashMap<>();
        for (Store store : stores) {
            siteRepo.findByStoreId(store.getId()).stream().findFirst()
                    .ifPresent(site -> siteMap.put(store.getId(), site));
        }
        model.addAttribute("stores", stores);
        model.addAttribute("managerAccounts", managerAccounts);
        model.addAttribute("siteMap", siteMap);

        // ============================================================
        // 员工列表（2026-10-18 用户要求「门店管理和员工管理合并一个」）
        //
        // 原来员工管理是独立页面 /merchant/staff，现在并到门店管理里。
        // 口径说明（几个不猜的地方）：
        //  · FACTORY_ADMIN 看到全部门店的员工；店长只看到本店的 ——
        //    否则店长能翻到别家店的员工手机号。
        //  · 角色下拉里的选项照抄 staff-form.html 的三个（店员/验光师/店长），
        //    不自己另造一套枚举；库里已有的 GUIDE/ADMIN 等角色在编辑时原样回显，
        //    下拉里没有对应项也不会被静默改掉（见页面里的 hidden 兜底）。
        // ============================================================
        List<StoreStaff> allStaff;
        try {
            allStaff = ("FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole()) || sessionStoreId == null)
                    ? staffRepository.findAll()
                    : staffRepository.findByStoreIdOrderByCreatedAtDesc(sessionStoreId);
        } catch (Exception e) {
            log.warn("[stores] 查询员工失败 err={}", e.getMessage());
            allStaff = List.of();
        }
        // 角色中文名给页面直接用，避免页面里散落一堆三元判断
        Map<String, String> roleNames = new LinkedHashMap<>();
        roleNames.put("STAFF", "店员");
        roleNames.put("OPTICIAN", "验光师");
        roleNames.put("MANAGER", "店长");
        roleNames.put("STORE_ADMIN", "门店管理员");
        roleNames.put("GUIDE", "导购");
        roleNames.put("FACTORY_ADMIN", "工厂管理员");
        Map<String, String> statusNames = new LinkedHashMap<>();
        statusNames.put("ACTIVE", "在职");
        statusNames.put("DISABLED", "已停用");
        model.addAttribute("staffList", allStaff);
        model.addAttribute("staffRoleNames", roleNames);
        model.addAttribute("staffStatusNames", statusNames);

        // ============================================================
        // 消费流水（2026-10-18 用户要求「门店管理里面消费流水10条显示，上下页切换」）
        //
        // 数据源：lc_payment_record（微信/支付宝/现金/刷卡都写这张表）。
        // 每页固定 10 条 —— 用户明确说的条数，不做成可调，避免又出现"配置项没人配"。
        //
        // 三个口径上的诚实处理：
        //  · 一笔订单可能有多条支付记录（重复发起付款码），
        //    所以流水条数 ≠ 订单数，页面上分开说，不混为一谈。
        //  · CREATED 是"已发起未支付"，不是收入。统计口径里单独列出来，
        //    不把它算进已收款金额 —— 那样数字会虚高。
        //  · 关联不到订单的孤儿流水（order_id 指向已删订单）显示「—」，
        //    不用空字符串冒充。
        // ============================================================
        int size = 10;
        int cur = (page == null || page < 1) ? 1 : page;
        List<PaymentRecord> flows;
        int totalFlows = 0;
        try {
            List<PaymentRecord> allFlows = paymentRepo.findBySiteIdOrderByCreatedAtDesc(
                    flowStoreId != null ? flowStoreId : (sessionStoreId != null ? sessionStoreId : 1L));
            if (flowStatus != null && !flowStatus.isBlank() && !"ALL".equalsIgnoreCase(flowStatus)) {
                final String st = flowStatus.trim().toUpperCase();
                allFlows = allFlows.stream().filter(f -> st.equals(f.getStatus())).toList();
            }
            totalFlows = allFlows.size();
            int from = Math.min((cur - 1) * size, totalFlows);
            int to = Math.min(from + size, totalFlows);
            flows = allFlows.subList(from, to);
            // 页码越界时（比如删了数据后停在第 3 页）自动回落，别停在空白页
            if (from >= totalFlows && totalFlows > 0) {
                cur = (totalFlows - 1) / size + 1;
                from = Math.min((cur - 1) * size, totalFlows);
                to = Math.min(from + size, totalFlows);
                flows = allFlows.subList(from, to);
            }
        } catch (Exception e) {
            log.warn("[stores] 查询消费流水失败 err={}", e.getMessage());
            flows = List.of();
            cur = 1;
        }
        // 一次把本页涉及的订单捞出来做映射，避免逐条查库（N+1）
        Map<Long, SpectacleOrder> flowOrderMap = new HashMap<>();
        if (!flows.isEmpty()) {
            List<Long> oidList = flows.stream().map(PaymentRecord::getOrderId)
                    .filter(Objects::nonNull).distinct().toList();
            if (!oidList.isEmpty()) {
                for (SpectacleOrder o : orderRepo.findAllById(oidList)) {
                    flowOrderMap.put(o.getId(), o);
                }
            }
        }
        int totalPages = Math.max(1, (totalFlows + size - 1) / size);
        model.addAttribute("flows", flows);
        model.addAttribute("flowOrderMap", flowOrderMap);
        model.addAttribute("flowPage", cur);
        model.addAttribute("flowTotal", totalFlows);
        model.addAttribute("flowTotalPages", totalPages);
        model.addAttribute("flowStatus", flowStatus);
        model.addAttribute("flowStoreId", flowStoreId);
        // 统计口径：只在「已收款(PAID)」上算金额，CREATED 不算收入
        model.addAttribute("flowStatusNames",
                Map.of("PAID", "已收款", "CREATED", "待支付", "REFUNDED", "已退款",
                        "CLOSED", "已关闭", "ALL", "全部"));

        model.addAttribute("pageTitle", "门店与员工管理");
        return "stores";
    }

    // ─── 新增门店（同时创建门店店长账号） ───
    @PostMapping("/stores/create")
    public String createStore(@RequestParam String storeName,
                              @RequestParam(required = false) String address,
                              @RequestParam(required = false) String phone,
                              @RequestParam String managerUsername,
                              @RequestParam(required = false) String bindDomain,
                              RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        managerUsername = managerUsername == null ? "" : managerUsername.trim();
        if (managerUsername.isEmpty()) {
            ra.addFlashAttribute("error", "请填写店长登录账号");
            return "redirect:/merchant/stores";
        }
        if (staffRepository.findByUsername(managerUsername).isPresent()) {
            ra.addFlashAttribute("error", "店长账号已存在，请更换账号");
            return "redirect:/merchant/stores";
        }
        // 2026-08-06 reasonix: 新增门店支持绑定域名
        String domain = bindDomain == null ? "" : bindDomain.trim().toLowerCase();
        if (!domain.isEmpty()) {
            if (!isValidStoreDomain(domain)) {
                ra.addFlashAttribute("error", "绑定域名格式不合法");
                return "redirect:/merchant/stores";
            }
            if (storeRepo.findByBindDomain(domain).isPresent()) {
                ra.addFlashAttribute("error", "该域名已被其他门店绑定");
                return "redirect:/merchant/stores";
            }
        }

        Store store = new Store();
        store.setFactoryId(factoryId);
        store.setStoreName(storeName);
        store.setAddress(address);
        store.setPhone(phone);
        store.setStoreType("SELF");
        store.setStatus("ACTIVE");
        store.setBindDomain(domain.isEmpty() ? null : domain);
        storeRepo.save(store);

        String managerPassword = generateStoreStaffPwd();
        StoreStaff manager = new StoreStaff();
        manager.setStoreId(store.getId());
        manager.setUsername(managerUsername);
        manager.setPassword(passwordEncoder.encode(managerPassword));
        manager.setRole("MANAGER");
        manager.setMustChangePassword(true);
        staffRepository.save(manager);

        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.create", MerchantSessionUtils.currentUserId(),
                MerchantSessionUtils.currentUsername(), AuditLogger.Result.SUCCESS,
                null, "store", String.valueOf(store.getId()), null, null);

        ra.addFlashAttribute("success", "门店创建成功；店长账号：" + managerUsername + "，初始密码：" + managerPassword);
        return "redirect:/merchant/stores";
    }

    @PostMapping("/stores/{id}/manager/reset-password")
    public String resetStoreManagerPassword(@PathVariable Long id, RedirectAttributes ra) {
        Store store = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (store == null || factoryId == null || !factoryId.equals(store.getFactoryId())) {
            ra.addFlashAttribute("error", "无权操作该门店");
            return "redirect:/merchant/stores";
        }
        StoreStaff manager = staffRepository.findByStoreIdOrderByCreatedAtDesc(id).stream()
                .filter(staff -> "MANAGER".equals(staff.getRole()))
                .findFirst().orElse(null);
        if (manager == null) {
            ra.addFlashAttribute("error", "该门店没有店长账号，请重新创建或联系管理员");
            return "redirect:/merchant/stores";
        }
        String newPassword = generateStoreStaffPwd();
        manager.setPassword(passwordEncoder.encode(newPassword));
        manager.setMustChangePassword(true);
        staffRepository.save(manager);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.manager.reset_password",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", "店长账号：" + manager.getUsername() + "，新初始密码：" + newPassword);
        return "redirect:/merchant/stores";
    }

    // ─── 门店绑定域名（2026-08-06 reasonix 新增，与商家管理一致） ───
    @PostMapping("/stores/{id}/domain")
    public String updateStoreDomain(@PathVariable Long id,
                                    @RequestParam(required = false) String bindDomain,
                                    RedirectAttributes ra) {
        Store store = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (store == null || factoryId == null || !factoryId.equals(store.getFactoryId())) {
            ra.addFlashAttribute("error", "无权操作该门店");
            return "redirect:/merchant/stores";
        }
        String domain = bindDomain == null ? "" : bindDomain.trim().toLowerCase();
        if (domain.isEmpty()) {
            store.setBindDomain(null);
            storeRepo.save(store);
            ra.addFlashAttribute("success", "已解绑门店域名");
            return "redirect:/merchant/stores";
        }
        if (!isValidStoreDomain(domain)) {
            ra.addFlashAttribute("error", "域名格式不合法");
            return "redirect:/merchant/stores";
        }
        var dup = storeRepo.findByBindDomain(domain).orElse(null);
        if (dup != null && !dup.getId().equals(id)) {
            ra.addFlashAttribute("error", "该域名已被其他门店绑定");
            return "redirect:/merchant/stores";
        }
        store.setBindDomain(domain);
        storeRepo.save(store);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.domain.update",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null,
                "{\"bindDomain\":\"" + domain + "\"}");
        ra.addFlashAttribute("success", "门店域名已绑定：" + domain);
        return "redirect:/merchant/stores";
    }

    // ─── 修改店长登录账号（2026-08-06 reasonix 新增） ───
    @PostMapping("/stores/{id}/manager/update-account")
    public String updateStoreManagerAccount(@PathVariable Long id,
                                            @RequestParam String loginAccount,
                                            RedirectAttributes ra) {
        Store store = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (store == null || factoryId == null || !factoryId.equals(store.getFactoryId())) {
            ra.addFlashAttribute("error", "无权操作该门店");
            return "redirect:/merchant/stores";
        }
        String acc = loginAccount == null ? "" : loginAccount.trim();
        if (acc.isEmpty()) {
            ra.addFlashAttribute("error", "登录账号不能为空");
            return "redirect:/merchant/stores";
        }
        if (!acc.matches("^[a-zA-Z0-9_\\-]{3,64}$")) {
            ra.addFlashAttribute("error", "账号仅支持字母数字下划线中划线，3-64位");
            return "redirect:/merchant/stores";
        }
        var dup = staffRepository.findByUsername(acc).orElse(null);
        if (dup != null && !dup.getStoreId().equals(id)) {
            ra.addFlashAttribute("error", "账号已被其他门店使用");
            return "redirect:/merchant/stores";
        }
        StoreStaff manager = staffRepository.findByStoreIdOrderByCreatedAtDesc(id).stream()
                .filter(staff -> "MANAGER".equals(staff.getRole()))
                .findFirst().orElse(null);
        if (manager == null) {
            ra.addFlashAttribute("error", "该门店没有店长账号");
            return "redirect:/merchant/stores";
        }
        manager.setUsername(acc);
        staffRepository.save(manager);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.manager.updateAccount",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", "店长登录账号已更新为：" + acc);
        return "redirect:/merchant/stores";
    }

    // ─── 修改店长登录密码（2026-08-06 reasonix 新增，可指定新密码） ───
    @PostMapping("/stores/{id}/manager/update-password")
    public String updateStoreManagerPassword(@PathVariable Long id,
                                             @RequestParam(required = false) String newPassword,
                                             RedirectAttributes ra) {
        Store store = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (store == null || factoryId == null || !factoryId.equals(store.getFactoryId())) {
            ra.addFlashAttribute("error", "无权操作该门店");
            return "redirect:/merchant/stores";
        }
        StoreStaff manager = staffRepository.findByStoreIdOrderByCreatedAtDesc(id).stream()
                .filter(staff -> "MANAGER".equals(staff.getRole()))
                .findFirst().orElse(null);
        if (manager == null) {
            ra.addFlashAttribute("error", "该门店没有店长账号");
            return "redirect:/merchant/stores";
        }
        String pwd = (newPassword != null && !newPassword.isBlank()) ? newPassword : generateStoreStaffPwd();
        manager.setPassword(passwordEncoder.encode(pwd));
        manager.setMustChangePassword(false);
        staffRepository.save(manager);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.manager.updatePassword",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", "店长新密码已生效（仅本次显示）：" + pwd);
        return "redirect:/merchant/stores";
    }

    private boolean isValidStoreDomain(String d) {
        if (d == null || d.isEmpty()) return false;
        return d.matches("^[a-z0-9]([a-z0-9-]*[a-z0-9])?(\\.[a-z0-9]([a-z0-9-]*[a-z0-9])?)+$");
    }


    /**
     * 全渠道运营控制大屏（全屏独立页面，无侧边栏）
     */
    @GetMapping("/stores/{id}/fullscreen")
    public String storeFullscreen(@PathVariable Long id, Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            String role = MerchantSessionUtils.currentRole();
            if ("FACTORY_ADMIN".equals(role)) return "redirect:/merchant/stores";
            Long sid = MerchantSessionUtils.currentStoreId();
            return sid != null ? "redirect:/merchant/stores/" + sid : "redirect:/merchant/board/fullscreen";
        }
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/fullscreen" : "redirect:/merchant/board/fullscreen";
        }
        model.addAttribute("storeId", id);
        model.addAttribute("storeName", store.getStoreName());
        return "store-board-fullscreen";
    }

    /**
     * 门店数据大屏: 门店经营数据统计 (2026-08-10 reasonix 新增)
     */
    @GetMapping("/stores/{id}/board")
    public String storeBoard(@PathVariable Long id, Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            String role = MerchantSessionUtils.currentRole();
            if ("FACTORY_ADMIN".equals(role)) return "redirect:/merchant/stores";
            Long sid = MerchantSessionUtils.currentStoreId();
            return sid != null ? "redirect:/merchant/stores/" + sid : "redirect:/merchant/board/fullscreen";
        }
        // 越权防护: 门店员工只能看自己门店
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/board" : "redirect:/merchant/board/fullscreen";
        }
        // ── 经营统计 ──
        List<SpectacleOrder> orders = orderRepo.findByStoreIdOrderByCreatedAtDesc(id);
        java.time.LocalDateTime todayStart = java.time.LocalDate.now().atStartOfDay();
        long orderTotal = orders.size();
        long orderToday = orders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().isAfter(todayStart))
                .count();
        java.math.BigDecimal salesTotal = orders.stream()
                .map(SpectacleOrder::getTotalAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long tryonTotal = tryonRepo.countByStoreId(id);
        List<TryonRecord> allTryons = tryonRepo.findByStoreIdOrderByCreatedAtDesc(id);
        long tryonToday = allTryons.stream()
                .filter(t -> t.getCreatedAt() != null && t.getCreatedAt().isAfter(todayStart))
                .count();
        // 订单状态分布
        java.util.Map<String, Long> statusCount = new java.util.LinkedHashMap<>();
        for (SpectacleOrder o : orders) {
            String st = o.getStatus() != null ? o.getStatus() : "UNKNOWN";
            statusCount.merge(st, 1L, Long::sum);
        }
        // 最近订单(10条)
        List<SpectacleOrder> recentOrders = orders.stream().limit(10).collect(java.util.stream.Collectors.toList());
        // 最近试戴(10条)
        List<TryonRecord> recentTryons = allTryons.stream()
                .limit(10).collect(java.util.stream.Collectors.toList());
        // 配额/员工/消费
        StoreQuotaTryon t = sTryonRepo.findByStoreId(id).orElse(new StoreQuotaTryon());
        StoreQuotaModel m = sModelRepo.findByStoreId(id).orElse(new StoreQuotaModel());
        List<StoreStaff> staffList = staffRepository.findByStoreIdOrderByCreatedAtDesc(id);
        long guideCount = staffList.stream().filter(s -> s.getRole() != null && "GUIDE".equals(s.getRole())).count();
        List<QuotaConsumption> consumptions = consumptionRepo.findByStoreIdOrderByCreatedAtDesc(id);
        long consumptionTokens = consumptions.stream()
                .mapToLong(QuotaConsumption::getModelTokens).sum();

        model.addAttribute("store", store);
        model.addAttribute("orderTotal", orderTotal);
        model.addAttribute("orderToday", orderToday);
        model.addAttribute("salesTotal", salesTotal);
        model.addAttribute("tryonTotal", tryonTotal);
        model.addAttribute("tryonToday", tryonToday);
        model.addAttribute("statusCount", statusCount);
        model.addAttribute("recentOrders", recentOrders);
        model.addAttribute("recentTryons", recentTryons);
        model.addAttribute("tryon", t);
        model.addAttribute("quotaModel", m);
        model.addAttribute("staffList", staffList);
        model.addAttribute("logs", consumptions);
        model.addAttribute("guideCount", guideCount);
        model.addAttribute("consumptionCount", consumptions.size());
        model.addAttribute("consumptionTokens", consumptionTokens);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(role));
        model.addAttribute("pageTitle", "控制数据大屏 - " + store.getStoreName());
        return "store-board";
    }

    @GetMapping("/stores/{id}")
    public String storeDetail(@PathVariable Long id, Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            // 门店不存在: FACTORY_ADMIN 重定向列表, 其他人重定向自己的门店
            String role = MerchantSessionUtils.currentRole();
            if ("FACTORY_ADMIN".equals(role)) {
                return "redirect:/merchant/stores";
            }
            Long sid = MerchantSessionUtils.currentStoreId();
            return sid != null ? "redirect:/merchant/stores/" + sid : "redirect:/merchant/board/fullscreen";
        }
        // 越权防护: StoreStaff(MANAGER/STAFF/OPTICIAN/GUIDE) 只能访问自己的门店
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role)) {
            // 越权: StoreStaff 只能访问自己的门店, 否则重定向到自己门店
            if (sessionStoreId == null || !sessionStoreId.equals(id)) {
                if (sessionStoreId != null) {
                    return "redirect:/merchant/stores/" + sessionStoreId;
                }
                return "redirect:/merchant/board/fullscreen";
            }
        }
        StoreQuotaTryon t = sTryonRepo.findByStoreId(id).orElse(new StoreQuotaTryon());
        StoreQuotaModel m = sModelRepo.findByStoreId(id).orElse(new StoreQuotaModel());
        // 本店员工列表（门店后台视角）
        List<StoreStaff> staffList = staffRepository.findByStoreIdOrderByCreatedAtDesc(id);
        model.addAttribute("store", store);
        model.addAttribute("tryon", t);
        model.addAttribute("quotaModel", m);
        model.addAttribute("logs", consumptionRepo.findByStoreIdOrderByCreatedAtDesc(id));
        model.addAttribute("staffList", staffList);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(role));
        model.addAttribute("pageTitle", "门店后台 - " + store.getStoreName());
        return "store-detail";
    }


    /**
     * 顾客数据（导购管理视角）：本店产生试戴的顾客列表 (2026-08-16 hermes 新增)
     */
        /**
     * 会员数据页（全渠道统一会员）: 查 lc_store_member 按 store_id + 可选 channel 筛选
     * 显示 姓名/手机号/渠道/试戴次数/最近试戴/操作(开单)
     */
    @GetMapping("/stores/{id}/customers")
    public String storeCustomers(@PathVariable Long id, @RequestParam(required = false) String channel,
                                @RequestParam(required = false) String tryonSource,
                                @RequestParam(required = false, defaultValue = "1") int page,
                                @RequestParam(required = false, defaultValue = "10") int size,
                                Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            String role = MerchantSessionUtils.currentRole();
            if ("FACTORY_ADMIN".equals(role)) return "redirect:/merchant/stores";
            Long sid = MerchantSessionUtils.currentStoreId();
            return sid != null ? "redirect:/merchant/stores/" + sid + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        // 全渠道会员: 从 lc_store_member 读取 (ONLINE/TRYON/MANUAL/OFFLINE)
        List<StoreMember> members = (channel != null && !channel.isBlank())
                ? memberRepo.findByStoreIdAndChannel(id, channel)
                : memberRepo.findByStoreId(id);
        // 批量取试戴次数(按 user_id 关联 lc_tryon_record.customer_id)
        Map<Long, Long> tryonCountMap = new HashMap<>();
        Map<Long, LocalDateTime> lastTryonMap = new HashMap<>();
        Map<Long, String> tryonSourceMap = new HashMap<>();
        Map<Long, String> deviceSnMap = new HashMap<>();
        List<Long> userIds = members.stream().map(StoreMember::getUserId).filter(Objects::nonNull).toList();
        if (!userIds.isEmpty()) {
            for (TryonRecord tr : tryonRepo.findByCustomerIdInOrderByCreatedAtDesc(userIds)) {
                tryonCountMap.merge(tr.getCustomerId(), 1L, Long::sum);
                lastTryonMap.putIfAbsent(tr.getCustomerId(), tr.getCreatedAt());
                if (!tryonSourceMap.containsKey(tr.getCustomerId())) {
                    tryonSourceMap.put(tr.getCustomerId(), tr.getSource());
                    if (tr.getDeviceSn() != null) deviceSnMap.put(tr.getCustomerId(), tr.getDeviceSn());
                }
            }
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        for (StoreMember m : members) {
            Map<String, Object> row = new HashMap<>();
            row.put("memberId", m.getId());
            row.put("name", m.getName() != null ? m.getName() : "-");
            row.put("phone", m.getPhone() != null ? m.getPhone() : "-");
            row.put("channel", m.getChannel() != null ? m.getChannel() : "MANUAL");
            row.put("channelName", channelName(m.getChannel()));
            row.put("tryonCount", tryonCountMap.getOrDefault(m.getUserId(), 0L));
            row.put("lastTryon", lastTryonMap.get(m.getUserId()));
            row.put("tryonSource", tryonSourceMap.get(m.getUserId()));
            row.put("tryonSourceName", tryonSourceName(tryonSourceMap.get(m.getUserId())));
            row.put("deviceSn", deviceSnMap.get(m.getUserId()));
            row.put("userId", m.getUserId());
            row.put("lastVisitAt", m.getLastVisitAt());
            rows.add(row);
        }
        // 试戴来源过滤
        if (tryonSource != null && !tryonSource.isEmpty()) {
            rows = rows.stream().filter(r -> tryonSource.equals(r.get("tryonSource"))).collect(java.util.stream.Collectors.toList());
        }

        // 分页
        int total = rows.size();
        int totalPages = (total + size - 1) / size;
        if (totalPages < 1) totalPages = 1;
        if (page < 1) page = 1;
        if (page > totalPages) page = totalPages;
        int fromIndex = (page - 1) * size;
        int toIndex = Math.min(fromIndex + size, total);
        List<Map<String, Object>> pageRows = fromIndex >= total ? List.of() : rows.subList(fromIndex, toIndex);

        // 会员统计数据
        long totalMembers = rows.size();
        LocalDateTime todayStart = LocalDateTime.now().toLocalDate().atStartOfDay();
        LocalDateTime weekStart = todayStart.minusDays(todayStart.getDayOfWeek().getValue() - 1);
        LocalDateTime monthStart = todayStart.withDayOfMonth(1);

        long todayNew = members.stream().filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(todayStart)).count();
        long weekNew = members.stream().filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(weekStart)).count();
        long monthNew = members.stream().filter(m -> m.getCreatedAt() != null && !m.getCreatedAt().isBefore(monthStart)).count();
        long totalTryonCount = tryonCountMap.values().stream().mapToLong(Long::longValue).sum();
        long membersWithTryon = tryonCountMap.size();

        model.addAttribute("store", store);
        model.addAttribute("customerRows", pageRows);
        model.addAttribute("total", total);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("totalMembers", totalMembers);
        model.addAttribute("todayNew", todayNew);
        model.addAttribute("weekNew", weekNew);
        model.addAttribute("monthNew", monthNew);
        model.addAttribute("totalTryonCount", totalTryonCount);
        model.addAttribute("membersWithTryon", membersWithTryon);
        model.addAttribute("selectedChannel", channel);
        model.addAttribute("selectedTryonSource", tryonSource);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(role));
        model.addAttribute("pageTitle", "会员数据 - " + store.getStoreName());
        return "customers";
    }

    /**
     * 导出会员数据 Excel(CSV), 遵循当前全部筛选条件
     */
    @GetMapping("/stores/{id}/customers/export")
    public void exportCustomers(@PathVariable Long id,
                                @RequestParam(required = false) String channel,
                                @RequestParam(required = false) String tryonSource,
                                HttpServletResponse response) throws Exception {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            response.sendError(HttpServletResponse.SC_NOT_FOUND, "门店不存在");
            return;
        }
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=customers_export.csv");
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("会员姓名,手机号,渠道,试戴来源,试戴次数,最近试戴时间,最后到店时间,用户ID\n");

        // 全渠道会员: 从 lc_store_member 读取
        List<StoreMember> members = (channel != null && !channel.isBlank())
                ? memberRepo.findByStoreIdAndChannel(id, channel)
                : memberRepo.findByStoreId(id);
        // 批量取试戴次数
        Map<Long, Long> tryonCountMap = new HashMap<>();
        Map<Long, LocalDateTime> lastTryonMap = new HashMap<>();
        Map<Long, String> tryonSourceMap = new HashMap<>();
        List<Long> userIds = members.stream().map(StoreMember::getUserId).filter(Objects::nonNull).toList();
        if (!userIds.isEmpty()) {
            for (TryonRecord tr : tryonRepo.findByCustomerIdInOrderByCreatedAtDesc(userIds)) {
                tryonCountMap.merge(tr.getCustomerId(), 1L, Long::sum);
                lastTryonMap.putIfAbsent(tr.getCustomerId(), tr.getCreatedAt());
                if (!tryonSourceMap.containsKey(tr.getCustomerId())) {
                    tryonSourceMap.put(tr.getCustomerId(), tr.getSource());
                }
            }
        }
        for (StoreMember m : members) {
            String memberTryonSource = tryonSourceMap.get(m.getUserId());
            // 试戴来源过滤
            if (tryonSource != null && !tryonSource.isEmpty() && !tryonSource.equals(memberTryonSource)) {
                continue;
            }
            writer.write(String.valueOf(m.getName() != null ? m.getName() : "") + ",");
            writer.write(String.valueOf(m.getPhone() != null ? m.getPhone() : "") + ",");
            writer.write(channelName(m.getChannel()) + ",");
            writer.write(tryonSourceName(memberTryonSource) + ",");
            writer.write(String.valueOf(tryonCountMap.getOrDefault(m.getUserId(), 0L)) + ",");
            writer.write(String.valueOf(lastTryonMap.get(m.getUserId()) != null ? lastTryonMap.get(m.getUserId()) : "") + ",");
            writer.write(String.valueOf(m.getLastVisitAt() != null ? m.getLastVisitAt() : "") + ",");
            writer.write(String.valueOf(m.getUserId() != null ? m.getUserId() : "") + "\n");
        }
        writer.flush();
    }

    /**
     * 会员档案：会员信息 + AI试戴记录明细 (2026-09-08)
     * GET /merchant/stores/{id}/customers/{memberId}
     * 试戴记录按 member.userId 关联 lc_tryon_record.customer_id
     */
    @GetMapping("/stores/{id}/customers/{memberId}")
    public String customerProfile(@PathVariable Long id, @PathVariable Long memberId, Model model) {
        Store store = storeRepo.findById(id).orElse(null);
        if (store == null) {
            return "redirect:/merchant/board/fullscreen";
        }
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        StoreMember member = memberRepo.findById(memberId).orElse(null);
        if (member == null) {
            return "redirect:/merchant/stores/" + id + "/customers";
        }
        List<TryonRecord> records = member.getUserId() != null
                ? tryonRepo.findByCustomerIdOrderByCreatedAtDesc(member.getUserId())
                : new ArrayList<>();
        // 查询会员的全部订单：根据 user_id 查询，而不是 member_id
        List<SpectacleOrder> orders = member.getUserId() != null
                ? orderRepo.findByMemberIdOrderByCreatedAtDesc(member.getUserId())
                : new ArrayList<>();
        // 查询会员的地址
        List<Address> addresses = member.getUserId() != null
                ? addressRepo.findByUserIdOrderByIsDefaultDescCreatedAtDesc(member.getUserId())
                : new ArrayList<>();
        // 查询会员的优惠券
        List<CouponRecord> coupons = couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(member.getId());
        // 查询会员的积分记录
        List<PointsLog> pointsLogs = pointsLogRepo.findByMemberIdOrderByCreatedAtDesc(member.getId(), 
            org.springframework.data.domain.PageRequest.of(0, 10)).getContent();

        model.addAttribute("store", store);
        model.addAttribute("member", member);
        model.addAttribute("records", records);
        model.addAttribute("orders", orders);
        model.addAttribute("addresses", addresses);
        model.addAttribute("coupons", coupons);
        model.addAttribute("pointsLogs", pointsLogs);
        model.addAttribute("pageTitle", "会员档案 - " + (member.getName() != null ? member.getName() : "会员" + memberId));
        return "customer-profile";
    }

    /** 试戴来源中文名 */
    private String tryonSourceName(String src) {
        if (src == null) return null;
        return switch (src) {
            case "ONLINE" -> "线上试戴";
            case "DEVICE" -> "AI试戴机";
            case "KIOSK" -> "试戴舱";
            case "MOBILE" -> "手机试戴";
            case "PC" -> "电脑试戴";
            default -> src;
        };
    }

    /** 渠道中文名 */
    private String channelName(String ch) {
        if (ch == null) return "手动添加";
        return switch (ch) {
            case "ONLINE" -> "线上";
            case "TRYON" -> "试戴舱";
            case "OFFLINE" -> "线下";
            default -> "手动添加";
        };
    }

    /**
     * 手动添加会员 (channel=MANUAL)
     */
    @PostMapping("/stores/{id}/members/add")
    public String addMember(@PathVariable Long id,
                            @RequestParam String name,
                            @RequestParam(required = false) String phone,
                            RedirectAttributes ra) {
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        StoreMember m = new StoreMember();
        m.setStoreId(id);
        m.setName(name);
        m.setPhone(phone != null ? phone.trim() : null);
        m.setChannel("MANUAL");
        m.setStatus("ACTIVE");
        m.setLastVisitAt(LocalDateTime.now());
        memberRepo.save(m);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "member.add", m.getId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store_member", String.valueOf(m.getId()), null, null);
        ra.addFlashAttribute("success", "会员已添加");
        return "redirect:/merchant/stores/" + id + "/customers";
    }

    /**
     * 会员开单: 写 lc_spectacle_order, status=PENDING_PROCESS, pickupCode=6位随机
     */
    @PostMapping("/stores/{id}/members/{memberId}/order")
    public String createMemberOrder(@PathVariable Long id,
                                    @PathVariable Long memberId,
                                    @RequestParam(required = false) Long frameId,
                                    @RequestParam(required = false) String frameName,
                                    @RequestParam(required = false) java.math.BigDecimal framePrice,
                                    @RequestParam(required = false) Long lensId,
                                    @RequestParam(required = false) String lensName,
                                    @RequestParam(required = false) java.math.BigDecimal lensPrice,
                                    @RequestParam(required = false) java.math.BigDecimal processingFee,
                                    @RequestParam(required = false) String paymentMethod,
                                    @RequestParam(required = false) String processMode,
                                    @RequestParam(required = false) String deliveryMode,
                                    @RequestParam(required = false) String expressCompany,
                                    @RequestParam(required = false) String expressNo,
                                    @RequestParam(required = false) String receiverName,
                                    @RequestParam(required = false) String receiverPhone,
                                    @RequestParam(required = false) String receiverAddress,
                                    @RequestParam(required = false) String urgent,
                                    @RequestParam(required = false) String notes,
                                    RedirectAttributes ra) {
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!"FACTORY_ADMIN".equals(role) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            return sessionStoreId != null ? "redirect:/merchant/stores/" + sessionStoreId + "/customers" : "redirect:/merchant/board/fullscreen";
        }
        StoreMember member = memberRepo.findById(memberId).orElse(null);
        if (member == null || !member.getStoreId().equals(id)) {
            ra.addFlashAttribute("error", "会员不存在或不属于该门店");
            return "redirect:/merchant/stores/" + id + "/customers";
        }
        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(generateOrderNo());
        order.setStoreId(id);
        order.setMemberId(member.getId());
        order.setConsumerName(member.getName());
        order.setConsumerPhone(member.getPhone());
        order.setFrameId(frameId);
        order.setFrameName(frameName);
        order.setFramePrice(framePrice);
        order.setLensId(lensId);
        order.setLensName(lensName);
        order.setLensPrice(lensPrice);
        order.setProcessingFee(processingFee);
        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        if (framePrice != null) total = total.add(framePrice);
        if (lensPrice != null) total = total.add(lensPrice);
        if (processingFee != null) total = total.add(processingFee);
        order.setTotalAmount(total);
        order.setPaymentMethod(paymentMethod);
        order.setProcessMode(processMode);
        order.setDeliveryMode(deliveryMode);
        order.setExpressCompany(expressCompany);
        order.setExpressNo(expressNo);
        order.setReceiverName(receiverName);
        order.setReceiverPhone(receiverPhone);
        order.setReceiverAddress(receiverAddress);
        order.setUrgent("URGENT".equals(urgent) ? "URGENT" : "NORMAL");
        order.setNotes(notes);
        order.setStatus("PENDING_PROCESS");
        order.setOrderSource("WALK_IN");
        order.setPickupCode(String.format("%06d", new Random().nextInt(1000000)));
        // 开单店员
        Long staffId = MerchantSessionUtils.currentUserId();
        order.setStaffId(staffId);
        String staffName = MerchantSessionUtils.currentUsername();
        if (staffId != null) {
            staffRepository.findById(staffId).ifPresent(s -> {
                order.setStaffName(s.getRealName() != null && !s.getRealName().isEmpty() ? s.getRealName() : s.getUsername());
            });
        }
        if (order.getStaffName() == null) order.setStaffName(staffName);
        order.setSubmittedAt(LocalDateTime.now());
        orderRepo.save(order);
        // 同步到前台订单表（线下订单）
        orderSyncService.syncToSiteOrder(order, null);
        // 更新会员最后到店时间
        member.setLastVisitAt(LocalDateTime.now());
        memberRepo.save(member);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "member.order", order.getId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "spectacle_order", order.getOrderNo(), null, null);
        ra.addFlashAttribute("success", "开单成功，单号 " + order.getOrderNo() + "（取镜码 " + order.getPickupCode() + "）");
        return "redirect:/merchant/orders";
    }

    // ===== AJAX 开单 + 收款流程 =====

    @PostMapping("/stores/{id}/members/{memberId}/order-ajax")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> createMemberOrderAjax(@PathVariable Long id,
                                    @PathVariable Long memberId,
                                    @RequestParam(required = false) String itemsJson,
                                    @RequestParam(required = false) java.math.BigDecimal processingFee,
                                    @RequestParam(required = false) java.math.BigDecimal optometryFee,
                                    @RequestParam(required = false) java.math.BigDecimal discountAmount,
                                    @RequestParam(required = false) java.math.BigDecimal depositAmount,
                                    @RequestParam(required = false) String paymentMethod,
                                    @RequestParam(required = false) String processMode,
                                    @RequestParam(required = false) String deliveryMode,
                                    @RequestParam(required = false) String urgent,
                                    @RequestParam(required = false) String notes) {
        Map<String, Object> result = new HashMap<>();
        StoreMember member = memberRepo.findById(memberId).orElse(null);
        if (member == null || !member.getStoreId().equals(id)) {
            result.put("success", false);
            result.put("error", "会员不存在");
            return result;
        }
        SpectacleOrder order = new SpectacleOrder();
        order.setOrderNo(generateOrderNo());
        order.setStoreId(id);
        order.setMemberId(member.getId());
        order.setConsumerName(member.getName());
        order.setConsumerPhone(member.getPhone());
        order.setOrderSource("GUIDE");
        order.setStatus("PENDING_PROCESS");
        order.setPickupCode(String.format("%06d", new Random().nextInt(1000000)));

        // Parse itemsJson to compute total
        java.math.BigDecimal total = java.math.BigDecimal.ZERO;
        StringBuilder frameSummary = new StringBuilder();
        if (itemsJson != null && !itemsJson.isEmpty()) {
            try {
                com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
                List<Map<String, Object>> items = mapper.readValue(itemsJson,
                    new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {});
                for (Map<String, Object> item : items) {
                    java.math.BigDecimal price = item.get("price") != null ?
                        new java.math.BigDecimal(item.get("price").toString()) : java.math.BigDecimal.ZERO;
                    int qty = item.get("qty") != null ?
                        Integer.parseInt(item.get("qty").toString()) : 1;
                    java.math.BigDecimal subtotal = price.multiply(java.math.BigDecimal.valueOf(qty));
                    total = total.add(subtotal);
                    if (frameSummary.length() > 0) frameSummary.append("; ");
                    frameSummary.append(item.getOrDefault("name", ""));
                    if (qty > 1) frameSummary.append(" x").append(qty);
                }
            } catch (Exception e) {
                result.put("success", false);
                result.put("error", "商品数据格式错误: " + e.getMessage());
                return result;
            }
        }
        if (processingFee != null) total = total.add(processingFee);
        if (optometryFee != null) total = total.add(optometryFee);
        if (discountAmount != null) total = total.subtract(discountAmount);
        order.setFrameName(frameSummary.length() > 0 ? frameSummary.toString() : "商品订单");
        order.setFramePrice(total);
        order.setProcessingFee(processingFee);
        order.setTotalAmount(total);
        order.setPaymentMethod(paymentMethod);
        order.setProcessMode(processMode);
        order.setDeliveryMode(deliveryMode);
        order.setUrgent("URGENT".equals(urgent) ? "URGENT" : "NORMAL");
        order.setNotes(notes);
        order.setStaffId(MerchantSessionUtils.currentUserId());
        order.setStaffName(MerchantSessionUtils.currentUsername());
        order.setSubmittedAt(LocalDateTime.now());
        orderRepo.save(order);
        // 同步到前台订单表（线下订单）
        try {
            com.fasterxml.jackson.databind.ObjectMapper mapper = new com.fasterxml.jackson.databind.ObjectMapper();
            List<Map<String, Object>> syncItems = itemsJson != null ? mapper.readValue(itemsJson,
                new com.fasterxml.jackson.core.type.TypeReference<List<Map<String, Object>>>() {}) : null;
            orderSyncService.syncToSiteOrder(order, syncItems);
        } catch (Exception e) {
            orderSyncService.syncToSiteOrder(order, null);
        }
        member.setLastVisitAt(LocalDateTime.now());
        memberRepo.save(member);

        result.put("success", true);
        result.put("orderId", order.getId());
        result.put("orderNo", order.getOrderNo());
        result.put("pickupCode", order.getPickupCode());
        result.put("totalAmount", total);
        result.put("memberName", member.getName());
        return result;
    }

    @PostMapping("/stores/{id}/orders/{orderId}/collect")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> collectOrderPayment(@PathVariable Long id,
                                    @PathVariable Long orderId,
                                    @RequestParam java.math.BigDecimal amount,
                                    @RequestParam String platform,
                                    @RequestParam(required = false) String ticketNo) {
        Map<String, Object> result = new HashMap<>();
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            result.put("success", false);
            result.put("error", "订单不存在");
            return result;
        }
        // Create payment record
        PaymentRecord record = new PaymentRecord();
        record.setSiteId(id);
        record.setOrderId(orderId);
        record.setOutTradeNo("PAY-" + System.currentTimeMillis());
        record.setPlatform(platform);
        record.setAmount(amount);
        record.setDescription("开单收款");
        record.setStatus("PAID");
        record.setPaidAt(LocalDateTime.now());
        if (ticketNo != null) record.setTicketNo(ticketNo);
        paymentRepo.save(record);

        // Update order status
        order.setStatus("PAID");
        order.setActualPayAmount(amount);
        order.setPayTime(LocalDateTime.now());
        orderRepo.save(order);

        result.put("success", true);
        result.put("paymentId", record.getId());
        result.put("outTradeNo", record.getOutTradeNo());
        result.put("message", "收款成功");
        return result;
    }

    @PostMapping("/stores/{id}/orders/{orderId}/deliver")
    @org.springframework.web.bind.annotation.ResponseBody
    public Map<String, Object> setDeliveryMode(@PathVariable Long id,
                                    @PathVariable Long orderId,
                                    @RequestParam String deliveryMode,
                                    @RequestParam(required = false) String expressCompany,
                                    @RequestParam(required = false) String expressNo,
                                    @RequestParam(required = false) String receiverName,
                                    @RequestParam(required = false) String receiverPhone,
                                    @RequestParam(required = false) String receiverAddress) {
        Map<String, Object> result = new HashMap<>();
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            result.put("success", false);
            result.put("error", "订单不存在");
            return result;
        }
        order.setDeliveryMode(deliveryMode);
        if ("EXPRESS".equals(deliveryMode)) {
            order.setExpressCompany(expressCompany);
            order.setExpressNo(expressNo);
            order.setReceiverName(receiverName);
            order.setReceiverPhone(receiverPhone);
            order.setReceiverAddress(receiverAddress);
        }
        // 根据商品属性判断是否需要加工
        String frameName = order.getFrameName();
        boolean needsProcessing = frameName != null && (
            frameName.contains("镜片") || frameName.contains("加工") ||
            frameName.contains("成镜") || frameName.contains("配镜") ||
            frameName.contains("近视") || frameName.contains("老花") ||
            frameName.contains("渐进") || frameName.contains("变色")
        );
        if (needsProcessing) {
            order.setStatus("PENDING_PROCESS");
            order.setProcessingStatus("PENDING");
            order.setProcessingProgress(0);
        } else {
            order.setStatus("PENDING_DELIVERY");
            order.setProcessingStatus("READY");
            order.setProcessingProgress(100);
        }
        orderRepo.save(order);
        result.put("success", true);
        result.put("message", "EXPRESS".equals(deliveryMode) ? "已设置为快递发货" : "已设置为到店自提");
        return result;
    }


    
    /**
     * 门店员工控制台
     */
    @GetMapping("/stores/{id}/staff-console")
    public String staffConsole(@PathVariable Long id, Model model) {
        model.addAttribute("storeId", id);
        return "h5/store-staff-console";
    }

    private String generateOrderNo() {
        return "SO" + System.currentTimeMillis() + String.format("%03d", new Random().nextInt(1000));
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
        if (!"FACTORY_ADMIN".equals(userRole) && (sessionStoreId == null || !sessionStoreId.equals(id))) {
            ra.addFlashAttribute("error", "无权操作其他门店");
            return "redirect:/merchant/stores/" + id;
        }
        // 店长无权创建其他店长
        if (!"FACTORY_ADMIN".equals(userRole) && "MANAGER".equals(role)) {
            ra.addFlashAttribute("error", "店长账号由商家管理员授权");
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

    @PostMapping("/stores/recharge")
    public String storeRecharge(@RequestParam Long storeId,
                                @RequestParam String quotaType,
                                @RequestParam int amount,
                                RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId).orElse(null);
        WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId).orElse(null);

        if ("TRYON".equals(quotaType)) {
            if (wqt != null && wqt.getBalance() >= amount) {
                wqt.setBalance(wqt.getBalance() - amount);
                wqt.setTotalDistributed(wqt.getTotalDistributed() + amount);
                wTryonRepo.save(wqt);

                StoreQuotaTryon s = sTryonRepo.findByStoreId(storeId).orElseGet(() -> {
                    StoreQuotaTryon n = new StoreQuotaTryon();
                    n.setStoreId(storeId);
                    return n;
                });
                s.setBalance(s.getBalance() + amount);
                s.setTotalRecharged(s.getTotalRecharged() + amount);
                sTryonRepo.save(s);
                QuotaConsumption qc = new QuotaConsumption();
                qc.setStoreId(storeId);
                qc.setQuotaType("TRYON");
                qc.setTryonCount(amount);
                qc.setSource("MERCHANT_RECHARGE");
                qc.setRemark("商家给门店充值 " + amount + " 次");
                consumptionRepo.save(qc);
                ra.addFlashAttribute("success", "充值成功: " + amount + "次");
            } else {
                ra.addFlashAttribute("error", "商家额度不足");
            }
        } else {
            if (wqm != null && wqm.getBalance() >= amount) {
                wqm.setBalance(wqm.getBalance() - amount);
                wqm.setTotalDistributed(wqm.getTotalDistributed() + amount);
                wModelRepo.save(wqm);

                StoreQuotaModel s = sModelRepo.findByStoreId(storeId).orElseGet(() -> {
                    StoreQuotaModel n = new StoreQuotaModel();
                    n.setStoreId(storeId);
                    return n;
                });
                s.setBalance(s.getBalance() + amount);
                s.setTotalRecharged(s.getTotalRecharged() + amount);
                sModelRepo.save(s);
                ra.addFlashAttribute("success", "充值成功: " + amount + " token");
            } else {
                ra.addFlashAttribute("error", "商家额度不足");
            }
        }
        return "redirect:/merchant/stores/" + storeId;
    }

    // ─── 财务 ───

    @GetMapping("/finance")
    public String finance(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId)
                .orElse(new WholesaleQuotaTryon());
        WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId)
                .orElse(new WholesaleQuotaModel());

        // 获取当前商家旗下门店的真实额度数据
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
        List<Map<String, Object>> storeQuotas = new ArrayList<>();
        for (Store s : stores) {
            Map<String, Object> sq = new LinkedHashMap<>();
            sq.put("storeName", s.getStoreName());
            StoreQuotaTryon st = sTryonRepo.findByStoreId(s.getId()).orElse(new StoreQuotaTryon());
            sq.put("tryonBalance", st.getBalance());
            StoreQuotaModel sm = sModelRepo.findByStoreId(s.getId()).orElse(new StoreQuotaModel());
            sq.put("modelBalance", sm.getBalance());
            storeQuotas.add(sq);
        }

        // 获取财务对账数据 - 订单收款明细
        List<SpectacleOrder> allOrders = orderRepo.findAll().stream()
                .sorted(Comparator.comparing(SpectacleOrder::getCreatedAt).reversed())
                .limit(50)
                .collect(Collectors.toList());

        // 财务统计
        java.math.BigDecimal totalOrderAmount = allOrders.stream()
                .map(SpectacleOrder::getTotalAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal totalPaidAmount = allOrders.stream()
                .map(SpectacleOrder::getActualPayAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal totalRefundAmount = allOrders.stream()
                .filter(o -> "REFUNDED".equals(o.getStatus()))
                .map(SpectacleOrder::getActualPayAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long totalOrderCount = allOrders.size();

        model.addAttribute("tryon", wqt);
        model.addAttribute("quotaModel", wqm);
        model.addAttribute("storeQuotas", storeQuotas);
        model.addAttribute("orders", allOrders);
        model.addAttribute("totalOrderAmount", totalOrderAmount);
        model.addAttribute("totalPaidAmount", totalPaidAmount);
        model.addAttribute("totalRefundAmount", totalRefundAmount);
        model.addAttribute("totalOrderCount", totalOrderCount);
        model.addAttribute("pageTitle", "财务对账");
        return "finance";
    }

    // ─── 收费管理 ───

    @GetMapping("/payments")
    public String payments(Model model,
                           @RequestParam(required = false) String platform,
                           @RequestParam(required = false) String status,
                           @RequestParam(required = false) String keyword) {
        // 获取所有支付记录
        List<PaymentRecord> allPayments = paymentRepo.findAll().stream()
                .sorted(Comparator.comparing(PaymentRecord::getCreatedAt).reversed())
                .collect(Collectors.toList());

        // 筛选
        List<PaymentRecord> filtered = allPayments;
        if (platform != null && !platform.isEmpty()) {
            filtered = filtered.stream().filter(p -> platform.equals(p.getPlatform())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            filtered = filtered.stream().filter(p -> status.equals(p.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            final String kw = keyword;
            filtered = filtered.stream()
                    .filter(p -> (p.getOutTradeNo() != null && p.getOutTradeNo().contains(kw))
                              || (p.getTransactionId() != null && p.getTransactionId().contains(kw))
                              || String.valueOf(p.getOrderId()).contains(kw))
                    .collect(Collectors.toList());
        }

        // 统计
        java.math.BigDecimal totalAmount = filtered.stream()
                .filter(p -> "PAID".equals(p.getStatus()))
                .map(PaymentRecord::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long totalCount = filtered.stream().filter(p -> "PAID".equals(p.getStatus())).count();
        java.math.BigDecimal wechatAmount = filtered.stream()
                .filter(p -> "PAID".equals(p.getStatus()) && "WECHAT".equals(p.getPlatform()))
                .map(PaymentRecord::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        java.math.BigDecimal alipayAmount = filtered.stream()
                .filter(p -> "PAID".equals(p.getStatus()) && "ALIPAY".equals(p.getPlatform()))
                .map(PaymentRecord::getAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

        model.addAttribute("payments", filtered);
        model.addAttribute("totalAmount", totalAmount);
        model.addAttribute("totalCount", totalCount);
        model.addAttribute("wechatAmount", wechatAmount);
        model.addAttribute("alipayAmount", alipayAmount);
        model.addAttribute("platform", platform);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "收费管理");
        return "payments";
    }

    // ─── 采购记录 ───
    // 注意：原 /purchases 路径与 MerchantQuotaController.purchases() 冲突，已改为 /purchases-old

    @GetMapping("/purchases-old")
    public String purchases(Model model) {
        List<QuotaPurchase> list = purchaseRepo.findByFactoryIdOrderByCreatedAtDesc(
                MerchantSessionUtils.currentFactoryId());
        model.addAttribute("purchases", list);
        model.addAttribute("pageTitle", "采购记录");
        return "purchases";
    }

    // ====== 库存管理 ======

    /**
     * 库存总览 — 全部门店镜架库存
     */
    @GetMapping("/inventory")
    public String inventory(@RequestParam(required = false) Long storeId,
                            @RequestParam(defaultValue = "0") int lowStock,
                            Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
        Set<Long> storeIds = stores.stream().map(Store::getId).collect(Collectors.toSet());

        List<StoreFrameInventory> allInv = invRepo.findByStoreIdIn(new ArrayList<>(storeIds));

        // 按门店过滤
        if (storeId != null) {
            Long sid = storeId;
            allInv = allInv.stream().filter(i -> sid.equals(i.getStoreId())).collect(Collectors.toList());
        }

        // 低库存过滤
        if (lowStock > 0) {
            int threshold = lowStock;
            allInv = allInv.stream().filter(i -> i.getQuantity() <= threshold).collect(Collectors.toList());
        }

        // 汇总低库存预警
        List<Map<String, Object>> lowStockAlerts = new ArrayList<>();
        for (Store s : stores) {
            for (StoreFrameInventory inv : invRepo.findByStoreId(s.getId())) {
                if (inv.getQuantity() <= 5) {
                    Map<String, Object> alert = new LinkedHashMap<>();
                    alert.put("storeName", s.getStoreName());
                    alert.put("frameName", inv.getFrameName());
                    alert.put("quantity", inv.getQuantity());
                    lowStockAlerts.add(alert);
                }
            }
        }

        // 按镜架汇总全部门店库存
        Map<String, Integer> totalByFrame = new LinkedHashMap<>();
        for (StoreFrameInventory inv : allInv) {
            String name = inv.getFrameName() != null ? inv.getFrameName() : "镜架#" + inv.getFrameId();
            totalByFrame.merge(name, inv.getQuantity(), Integer::sum);
        }

        model.addAttribute("inventories", allInv);
        model.addAttribute("stores", stores);
        model.addAttribute("storeId", storeId);
        model.addAttribute("lowStock", lowStock);
        model.addAttribute("lowStockAlerts", lowStockAlerts);
        model.addAttribute("totalByFrame", totalByFrame);
        model.addAttribute("pageTitle", "库存管理");
        return "inventory";
    }

    /**
     * 库存变更日志
     */
    @GetMapping("/inventory/logs")
    public String inventoryLogs(@RequestParam(required = false) Long storeId, Model model) {
        List<StoreInventoryLog> logs;
        if (storeId != null) {
            logs = invLogRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        } else {
            logs = invLogRepo.findAll().stream()
                    .sorted(Comparator.comparing(StoreInventoryLog::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                    .limit(200)
                    .collect(Collectors.toList());
        }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
        model.addAttribute("logs", logs);
        model.addAttribute("stores", stores);
        model.addAttribute("storeId", storeId);
        model.addAttribute("pageTitle", "库存日志");
        return "inventory-logs";
    }
}