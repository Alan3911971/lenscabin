package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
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
    private final StoreQuotaTryonRepository sTryonRepo;
    private final StoreQuotaModelRepository sModelRepo;
    private final QuotaConsumptionRepository consumptionRepo;
    private final SiteRepository siteRepo;
    private final StoreStaffRepository staffRepository;
    private final SpectacleOrderRepository orderRepo;
    private final TryonRecordRepository tryonRepo;
    private final UserRepository userRepo;
    private final PaymentRecordRepository paymentRepo;
    private final AiAutomationQueryService queryService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MerchantStoreController(StoreRepository storeRepo,
                                  StoreQuotaTryonRepository sTryonRepo,
                                  StoreQuotaModelRepository sModelRepo,
                                  QuotaConsumptionRepository consumptionRepo,
                                  SiteRepository siteRepo,
                                  StoreStaffRepository staffRepository,
                                  SpectacleOrderRepository orderRepo,
                                  TryonRecordRepository tryonRepo,
                                  UserRepository userRepo,
                                  PaymentRecordRepository paymentRepo,
                                  AiAutomationQueryService queryService) {
        this.storeRepo = storeRepo;
        this.sTryonRepo = sTryonRepo;
        this.sModelRepo = sModelRepo;
        this.consumptionRepo = consumptionRepo;
        this.siteRepo = siteRepo;
        this.staffRepository = staffRepository;
        this.orderRepo = orderRepo;
        this.tryonRepo = tryonRepo;
        this.userRepo = userRepo;
        this.paymentRepo = paymentRepo;
        this.queryService = queryService;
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
            // 口径（2026-10-18 修正，2026-12-02 补二级店）：
            //   · 厂商管理员 → 本工厂全部门店；
            //   · 母店（store_type=SELF，如 865）→ 本工厂全部门店，含个人开的二级分店，可进去管理；
            //   · 二级分店自己 → 只有自己那一家。
            if ("FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole())) {
                stores = factoryId != null ? storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId) : List.of();
            } else if (sessionStoreId != null) {
                Store own = storeRepo.findById(sessionStoreId).orElse(null);
                boolean master = com.lenscabin.merchant.config.MerchantScope.isMasterStore(storeRepo, own);
                if (master && factoryId != null) {
                    stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
                } else {
                    stores = (own != null) ? List.of(own) : List.of();
                }
            } else {
                stores = List.of();
            }
        } catch (Exception e) {
            log.warn("[stores] 查询门店失败 factoryId={} err={}", factoryId, e.getMessage());
            stores = List.of();
        }
        Map<Long, String> managerAccounts = new HashMap<>();
        // 店主（OWNER）是开店申请通过时总部自动建的账号，和店长（MANAGER）不是同一个人的号。
        // 两个都摆出来：店主看得到自己的号，老店没有店主时还能退回到店长。
        Map<Long, String> ownerAccounts = new HashMap<>();
        for (Store store : stores) {
            List<StoreStaff> storeStaff = staffRepository.findByStoreIdOrderByCreatedAtDesc(store.getId());
            storeStaff.stream()
                    .filter(staff -> "MANAGER".equals(staff.getRole()))
                    .findFirst()
                    .ifPresent(staff -> managerAccounts.put(store.getId(), staff.getUsername()));
            storeStaff.stream()
                    .filter(staff -> "OWNER".equals(staff.getRole()))
                    .findFirst()
                    .ifPresent(staff -> ownerAccounts.put(store.getId(), staff.getUsername()));
        }
        Map<Long, com.lenscabin.common.entity.Site> siteMap = new HashMap<>();
        for (Store store : stores) {
            siteRepo.findByStoreId(store.getId()).stream().findFirst()
                    .ifPresent(site -> siteMap.put(store.getId(), site));
        }
        model.addAttribute("stores", stores);
        model.addAttribute("managerAccounts", managerAccounts);
        model.addAttribute("ownerAccounts", ownerAccounts);
        model.addAttribute("siteMap", siteMap);
        // 2026-12-16：类型中文名走 MerchantScope 统一口径（自营 / 二级店 / 代理店），
        // 页面不再直接显示 SELF / SUPPLY 原文。
        Map<Long, String> typeLabels = new HashMap<>();
        for (Store store : stores) {
            typeLabels.put(store.getId(),
                    com.lenscabin.merchant.config.MerchantScope.storeTypeLabel(store));
        }
        model.addAttribute("typeLabels", typeLabels);

        // ============================================================
        // 门店层级分组（2026-12-16 新增）
        //
        // 为什么要分组：门店列表原先是一张平铺表格，一级店与二级店混在一起，
        // 只能靠类型标签辨认，看不出「谁发展了谁」——而「门店后台管理自己的二级店」
        // 正是这套层级要表达的核心信息。
        //
        // 口径说明（不猜的地方）：
        //  · 从属关系不靠新列（lc_store 没有 parent_store_id），而是按
        //    「同商家母店 + 门店类型」推导，与 MerchantScope 的既有二级店判据同源；
        //  · 类型为空的历史门店（如「试镜仓体验店」store_type=NULL）单列「其他门店」组，
        //    不塞进二级店 —— 否则页面会把它们伪装成有从属关系，运营会误判；
        //  · 统计口径：订单数 = 该店全部订单条数（不含状态过滤），成交额 = 订单实付金额合计，
        //    只用于分组卡片的量级参考，不作为财务口径（财务口径见「二级店分成」页）。
        // ============================================================
        List<com.lenscabin.merchant.config.MerchantScope.StoreGroup> storeGroups =
                com.lenscabin.merchant.config.MerchantScope.groupStores(storeRepo, stores);
        model.addAttribute("storeGroups", storeGroups);

        // 每家门店的订单量与成交额（分组卡片上的量级参考）
        Map<Long, Long> storeOrderCounts = new HashMap<>();
        Map<Long, java.math.BigDecimal> storeAmounts = new HashMap<>();
        for (Store store : stores) {
            List<com.lenscabin.common.entity.SpectacleOrder> so =
                    orderRepo.findByStoreIdOrderByCreatedAtDesc(store.getId());
            storeOrderCounts.put(store.getId(), (long) so.size());
            java.math.BigDecimal sum = java.math.BigDecimal.ZERO;
            for (com.lenscabin.common.entity.SpectacleOrder o : so) {
                java.math.BigDecimal amt = o.getActualPayAmount() != null ? o.getActualPayAmount()
                        : o.getTotalAmount();
                if (amt != null) sum = sum.add(amt);
            }
            storeAmounts.put(store.getId(), sum);
        }
        model.addAttribute("storeOrderCounts", storeOrderCounts);
        model.addAttribute("storeAmounts", storeAmounts);
        model.addAttribute("subStoreTotal", (long) stores.stream()
                .filter(com.lenscabin.merchant.config.MerchantScope::isSubStore).count());
        // 一级店数 = 一级店分组数；其他门店数由后端算，模板不做算术
        long primaryStoreCount = (long) storeGroups.stream()
                .filter(g -> "一级店".equals(g.kind)).count();
        model.addAttribute("primaryStoreCount", primaryStoreCount);
        model.addAttribute("otherStoreCount",
                (long) stores.size() - primaryStoreCount
                        - (long) stores.stream()
                                .filter(com.lenscabin.merchant.config.MerchantScope::isSubStore).count());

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
        roleNames.put("OWNER", "店主");
        roleNames.put("STORE_ADMIN", "门店管理员");
        roleNames.put("GUIDE", "导购");
        roleNames.put("FACTORY_ADMIN", "工厂管理员");
        Map<String, String> statusNames = new LinkedHashMap<>();
        statusNames.put("ACTIVE", "在职");
        statusNames.put("DISABLED", "已停用");
        model.addAttribute("staffList", allStaff);
        model.addAttribute("staffRoleNames", roleNames);
        model.addAttribute("staffStatusNames", statusNames);
        // 指标卡（2026-12-17 列表页标准块）：门店与员工全量构成（服务端统计），替代页面内原 .st-kpi 概览卡片
        long subStoreCount = (long) stores.stream()
                .filter(com.lenscabin.merchant.config.MerchantScope::isSubStore).count();
        model.addAttribute("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("门店总数", stores.size()),
                com.lenscabin.common.util.ListStats.stat("一级店", primaryStoreCount, "accent"),
                com.lenscabin.common.util.ListStats.stat("二级店", subStoreCount, "ok"),
                com.lenscabin.common.util.ListStats.stat("其他门店", (long) stores.size() - primaryStoreCount - subStoreCount, "warn"),
                com.lenscabin.common.util.ListStats.stat("员工总数", allStaff.size())
        ));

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
        long totalFlows = 0;
        try {
            // 2026-11-09 改真分页：原来是 findBySiteIdOrderByCreatedAtDesc 把全部门店流水
            // 读进内存再 subList 取 10 条。支付记录只增不减，门店开得越久这个列表越长。
            // 现在条件下推 + PageRequest 只取当前页；越界回落逻辑保留（删数据后停在第 3 页别停在空白页）。
            /* 2026-11-13-05 同族收口：flowStoreId 是页面筛选参数（优先保留）；没传时原实现回落
               sessionStoreId → 再静默回落 1L，未登录会翻到 1 号店的支付流水，且 FACTORY_ADMIN 的
               sessionStoreId 实为 factoryId（撞号），改走权威规则 resolvePcStore */
            final Long targetSite = flowStoreId != null ? flowStoreId
                    : queryService.resolvePcStore(sessionStoreId, factoryId, MerchantSessionUtils.currentRole());
            final String stFilter = (flowStatus != null && !flowStatus.isBlank()
                    && !"ALL".equalsIgnoreCase(flowStatus)) ? flowStatus.trim().toUpperCase() : null;
            final int pageSize = size;
            java.util.function.IntFunction<org.springframework.data.domain.Pageable> pageableFor = p ->
                    org.springframework.data.domain.PageRequest.of(Math.max(0, p - 1), pageSize,
                            org.springframework.data.domain.Sort.by(
                                    org.springframework.data.domain.Sort.Direction.DESC, "createdAt")
                                    .and(org.springframework.data.domain.Sort.by(
                                            org.springframework.data.domain.Sort.Direction.DESC, "id")));

            org.springframework.data.domain.Page<PaymentRecord> result = stFilter != null
                    ? paymentRepo.findBySiteIdAndStatus(targetSite, stFilter, pageableFor.apply(cur))
                    : paymentRepo.findBySiteId(targetSite, pageableFor.apply(cur));
            totalFlows = result.getTotalElements();
            if (result.isEmpty() && totalFlows > 0) {
                cur = (int) ((totalFlows - 1) / size + 1);
                result = stFilter != null
                        ? paymentRepo.findBySiteIdAndStatus(targetSite, stFilter, pageableFor.apply(cur))
                        : paymentRepo.findBySiteId(targetSite, pageableFor.apply(cur));
            }
            flows = result.getContent();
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
        int totalPages = (int) Math.max(1, (totalFlows + size - 1) / size);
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
        // 2026-12-02 提权防护：这个入口建的店是 store_type=SELF，
        // 门店角色（店长/店主）若能调，等于自己造一家「母店」拿到全商家视野。
        // 开店统一走「个人申请 → 总部开通」，这里只留给厂商管理员。
        if (!"FACTORY_ADMIN".equals(MerchantSessionUtils.currentRole())) {
            ra.addFlashAttribute("error", "新增门店请走开店申请，由总部开通");
            return "redirect:/merchant/stores";
        }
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
        if (store == null || !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            ra.addFlashAttribute("error", "无权操作该门店");
            return "redirect:/merchant/stores";
        }
        StoreStaff manager = resolveStoreLoginAccount(id);
        if (manager == null) {
            ra.addFlashAttribute("error", "该门店既没有店主账号也没有店长账号，请联系总部");
            return "redirect:/merchant/stores";
        }
        String newPassword = generateStoreStaffPwd();
        manager.setPassword(passwordEncoder.encode(newPassword));
        manager.setMustChangePassword(true);
        staffRepository.save(manager);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.manager.reset_password",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", roleLabel(manager) + "账号：" + manager.getUsername() + "，新初始密码：" + newPassword);
        return "redirect:/merchant/stores";
    }

    // ─── 门店绑定域名（2026-08-06 reasonix 新增，与商家管理一致） ───
    @PostMapping("/stores/{id}/domain")
    public String updateStoreDomain(@PathVariable Long id,
                                    @RequestParam(required = false) String bindDomain,
                                    RedirectAttributes ra) {
        Store store = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (store == null || !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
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
        if (store == null || !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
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
        StoreStaff manager = resolveStoreLoginAccount(id);
        if (manager == null) {
            ra.addFlashAttribute("error", "该门店既没有店主账号也没有店长账号，请联系总部");
            return "redirect:/merchant/stores";
        }
        manager.setUsername(acc);
        staffRepository.save(manager);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.manager.updateAccount",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", roleLabel(manager) + "登录账号已更新为：" + acc);
        return "redirect:/merchant/stores";
    }

    // ─── 修改店长登录密码（2026-08-06 reasonix 新增，可指定新密码） ───
    @PostMapping("/stores/{id}/manager/update-password")
    public String updateStoreManagerPassword(@PathVariable Long id,
                                             @RequestParam(required = false) String newPassword,
                                             RedirectAttributes ra) {
        Store store = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (store == null || !com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            ra.addFlashAttribute("error", "无权操作该门店");
            return "redirect:/merchant/stores";
        }
        StoreStaff manager = resolveStoreLoginAccount(id);
        if (manager == null) {
            ra.addFlashAttribute("error", "该门店既没有店主账号也没有店长账号，请联系总部");
            return "redirect:/merchant/stores";
        }
        String pwd = (newPassword != null && !newPassword.isBlank()) ? newPassword : generateStoreStaffPwd();
        manager.setPassword(passwordEncoder.encode(pwd));
        manager.setMustChangePassword(false);
        staffRepository.save(manager);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "store.manager.updatePassword",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "store", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", roleLabel(manager) + "新密码已生效（仅本次显示）：" + pwd);
        return "redirect:/merchant/stores";
    }

    /**
     * 门店后台能登录的那个人：有店主（OWNER）就用店主，老店没有店主再退回店长（MANAGER）。
     * <p>2026-12-02：开店申请通过时总部建的是 OWNER，而这里原先只认 MANAGER，
     * 结果「店长账号」列对这类店永远显示「-」，改账号改密码也点不动。</p>
     */
    private StoreStaff resolveStoreLoginAccount(Long storeId) {
        List<StoreStaff> list = staffRepository.findByStoreIdOrderByCreatedAtDesc(storeId);
        StoreStaff owner = list.stream()
                .filter(s -> "OWNER".equals(s.getRole()))
                .findFirst().orElse(null);
        if (owner != null) return owner;
        return list.stream()
                .filter(s -> "MANAGER".equals(s.getRole()))
                .findFirst().orElse(null);
    }

    private String roleLabel(StoreStaff staff) {
        if (staff == null) return "账号";
        if ("OWNER".equals(staff.getRole())) return "店主";
        if ("MANAGER".equals(staff.getRole())) return "店长";
        return "账号";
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
            // 2026-12-17：兜底也进大屏，绝不落到 /merchant/stores 管理页（用户口径：登录后进大屏）
            if ("FACTORY_ADMIN".equals(role)) return "redirect:/merchant/board/fullscreen";
            Long sid = MerchantSessionUtils.currentStoreId();
            return sid != null ? "redirect:/merchant/stores/" + sid + "/fullscreen" : "redirect:/merchant/board/fullscreen";
        }
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        /* 2026-12-02：母店（865 这类 SELF 一级店）可以进本厂二级店的运营大屏，
           统一按 MerchantScope 判定，不再只放行 FACTORY_ADMIN 和本店。 */
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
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
        // 越权防护: 二级分店只能看自己门店；母店/厂商管理员可看本商家其他门店
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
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
        model.addAttribute("storeName", store.getStoreName());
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
        // 指标卡（2026-12-17 列表页标准块）：替换原 4 张彩色概览卡；口径为本门店全量数据（服务端聚合）
        java.math.BigDecimal salesShown = salesTotal == null ? java.math.BigDecimal.ZERO : salesTotal;
        model.addAttribute("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("累计订单", orderTotal, "accent", "今日 +" + orderToday, "up"),
                com.lenscabin.common.util.ListStats.stat("累计销售额",
                        "¥" + salesShown.setScale(2, java.math.RoundingMode.HALF_UP), "ok", "按配镜订单总价汇总", ""),
                com.lenscabin.common.util.ListStats.stat("累计试戴", tryonTotal, "warn", "今日 +" + tryonToday, "up"),
                com.lenscabin.common.util.ListStats.stat("本店员工", staffList.size(), "", "消费记录 " + consumptions.size() + " 笔", "")
        ));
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
        // 越权防护: 二级分店只能访问自己的门店；母店/厂商管理员可进本商家其他门店
        String role = MerchantSessionUtils.currentRole();
        Long sessionStoreId = MerchantSessionUtils.currentStoreId();
        if (!com.lenscabin.merchant.config.MerchantScope.canManageStore(storeRepo, id)) {
            if (sessionStoreId != null) {
                return "redirect:/merchant/stores/" + sessionStoreId;
            }
            return "redirect:/merchant/board/fullscreen";
        }
        StoreQuotaTryon t = sTryonRepo.findByStoreId(id).orElse(new StoreQuotaTryon());
        StoreQuotaModel m = sModelRepo.findByStoreId(id).orElse(new StoreQuotaModel());
        // 本店员工列表（门店后台视角）
        List<StoreStaff> staffList = staffRepository.findByStoreIdOrderByCreatedAtDesc(id);
        model.addAttribute("store", store);
        model.addAttribute("storeName", store.getStoreName());
        model.addAttribute("tryon", t);
        model.addAttribute("quotaModel", m);
        model.addAttribute("logs", consumptionRepo.findByStoreIdOrderByCreatedAtDesc(id));
        model.addAttribute("staffList", staffList);
        model.addAttribute("isFactoryAdmin", "FACTORY_ADMIN".equals(role));
        model.addAttribute("pageTitle", "门店后台 - " + store.getStoreName());
        return "store-detail";
    }



    private String generateStoreStaffPwd() {
        String chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 10; i++) sb.append(chars.charAt(rnd.nextInt(chars.length())));
        return sb.toString();
    }

}