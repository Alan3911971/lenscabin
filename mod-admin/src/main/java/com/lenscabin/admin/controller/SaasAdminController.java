package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.audit.AuditLogger;
import com.lenscabin.common.audit.AuditLog;
import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.*;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import jakarta.persistence.EntityManager;
import jakarta.persistence.Query;
import org.springframework.transaction.annotation.Transactional;

@Controller
@RequestMapping("/admin/saas")
public class SaasAdminController {

    private final FactoryRepository factoryRepo;
    private final StoreRepository storeRepo;
    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final QuotaPurchaseRepository purchaseRepo;
    private final SysLogRepository sysLogRepo;
    private final AuditLogRepository auditLogRepo;
    private final SiteRepository siteRepo;
    private final UserRepository userRepo;
    private final MerchantProductRepository productRepo;
    private final SpectacleOrderRepository orderRepo;
    private final EntityManager em;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public SaasAdminController(FactoryRepository factoryRepo,
                               StoreRepository storeRepo,
                               WholesaleQuotaTryonRepository wTryonRepo,
                               WholesaleQuotaModelRepository wModelRepo,
                               QuotaPurchaseRepository purchaseRepo,
                               SysLogRepository sysLogRepo,
                               AuditLogRepository auditLogRepo,
                               SiteRepository siteRepo,
                               UserRepository userRepo,
                               MerchantProductRepository productRepo,
                               SpectacleOrderRepository orderRepo,
                               EntityManager em) {
        this.factoryRepo = factoryRepo;
        this.storeRepo = storeRepo;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.purchaseRepo = purchaseRepo;
        this.sysLogRepo = sysLogRepo;
        this.auditLogRepo = auditLogRepo;
        this.siteRepo = siteRepo;
        this.userRepo = userRepo;
        this.productRepo = productRepo;
        this.orderRepo = orderRepo;
        this.em = em;
    }

    @GetMapping
    public String dashboard(Model model) {
        model.addAttribute("factoryCount", factoryRepo.count());
        model.addAttribute("storeCount", storeRepo.count());
        model.addAttribute("purchaseCount", purchaseRepo.count());
        // 商品/库存/订单/销售统计
        long productCount = productRepo.count();
        long totalStock = productRepo.findAll().stream()
                .mapToInt(p -> p.getStock() != null ? p.getStock() : 0).sum();
        long orderCount = orderRepo.count();
        java.math.BigDecimal salesAmount = orderRepo.findAll().stream()
                .map(com.lenscabin.common.entity.SpectacleOrder::getTotalAmount)
                .filter(java.util.Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        model.addAttribute("productCount", productCount);
        model.addAttribute("totalStock", totalStock);
        model.addAttribute("orderCount", orderCount);
        model.addAttribute("salesAmount", salesAmount);
        model.addAttribute("factories", factoryRepo.findAll());
        model.addAttribute("tryonQuotas", wTryonRepo.findAll());
        model.addAttribute("modelQuotas", wModelRepo.findAll());
        // 2026-10-23：模板原写法 ${tryonQuotas.?[factoryId == f.id].iterator()} —— SpEL 选择体 .?[...]
        // 内引用外层 th:each 变量 f 必抛 EL1008E（tryonQuotas/factories 都非空才炸，属潜伏雷）。
        // 改为控制器预算 factoryId → 额度 的 Map，模板 Map[key] + 空判断取值。
        Map<Long, WholesaleQuotaTryon> tryonQuotaMap = new LinkedHashMap<>();
        for (WholesaleQuotaTryon t : wTryonRepo.findAll()) {
            if (t.getFactoryId() != null) tryonQuotaMap.put(t.getFactoryId(), t);
        }
        Map<Long, WholesaleQuotaModel> modelQuotaMap = new LinkedHashMap<>();
        for (WholesaleQuotaModel m : wModelRepo.findAll()) {
            if (m.getFactoryId() != null) modelQuotaMap.put(m.getFactoryId(), m);
        }
        model.addAttribute("tryonQuotaMap", tryonQuotaMap);
        model.addAttribute("modelQuotaMap", modelQuotaMap);
        // 指标卡：口径为全平台数据（替换原 2 行紫色 KPI 卡，统一标准块）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("商家总数", factoryRepo.count()),
                ListStats.stat("门店总数", storeRepo.count(), "ok"),
                ListStats.stat("商品总数", productCount),
                ListStats.stat("总库存", totalStock),
                ListStats.stat("总订单数", orderCount, "accent"),
                ListStats.stat("总销售额", "¥" + salesAmount, "accent"),
                ListStats.stat("采购单数", purchaseRepo.count(), "warn")
        ));
        model.addAttribute("pageTitle", "SaaS平台");
        return "admin/saas-dashboard";
    }

    @GetMapping("/factories")
    public String factories(Model model) {
        List<Map<String, Object>> enriched = new ArrayList<>();
        long activeCount = 0;
        long totalStores = 0;
        long boundDomainCount = 0;

        for (Factory f : factoryRepo.findAll()) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", f.getId());
            item.put("factoryName", f.getFactoryName());
            item.put("contactPerson", f.getContactPerson());
            item.put("phone", f.getPhone());
            item.put("level", f.getLevel());
            item.put("status", f.getStatus());
            item.put("createdAt", f.getCreatedAt());

            long storeCount = storeRepo.findByFactoryId(f.getId()).size();
            item.put("storeCount", storeCount);
            totalStores += storeCount;

            WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(f.getId()).orElse(null);
            item.put("tryonBalance", wqt != null ? wqt.getBalance() : 0);

            WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(f.getId()).orElse(null);
            item.put("modelBalance", wqm != null ? wqm.getBalance() : 0);

            if ("ACTIVE".equals(f.getStatus())) activeCount++;
            Site facSite = null;
            for (Site s : siteRepo.findAll()) {
                if (f.getId().equals(s.getFactoryId())) { facSite = s; break; }
            }
            if (facSite != null) {
                for (User u : userRepo.findAll()) {
                    if (facSite.getId().equals(u.getSiteId()) && "FACTORY_ADMIN".equals(u.getRole())) {
                        item.put("adminUsername", u.getUsername());
                        item.put("adminStatus", u.getStatus());
                        break;
                    }
                }
            }
            item.put("loginAccount", f.getLoginAccount());
            item.put("bindDomain", f.getBindDomain());
            item.put("domainStatus", f.getDomainStatus());
            if (f.getBindDomain() != null && !f.getBindDomain().trim().isEmpty()) boundDomainCount++;
            enriched.add(item);
        }

        model.addAttribute("factoryCount", factoryRepo.count());
        model.addAttribute("activeCount", activeCount);
        model.addAttribute("totalStores", totalStores);
        // 指标卡：口径为全量商家（替换原 3 张非标准 KPI 卡，统一标准块）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("商家总数", factoryRepo.count()),
                ListStats.stat("活跃商家", activeCount, "ok"),
                ListStats.stat("总门店数", totalStores),
                ListStats.stat("已绑定域名", boundDomainCount, "accent")
        ));
        model.addAttribute("factories", enriched);
        model.addAttribute("pageTitle", "商家管理");
        return "admin/saas-factories";
    }

    @PostMapping("/factories/create")
    public String createFactory(@RequestParam String factoryName,
                                @RequestParam(required = false) String contactPerson,
                                @RequestParam(required = false) String phone,
                                @RequestParam(required = false) String level,
                                @RequestParam(required = false) String loginAccount,
                                @RequestParam(required = false) String loginPwd,
                                @RequestParam(required = false) String bindDomain,
                                RedirectAttributes ra) {
        // 1. 校验并构建商家实体
        if (factoryName == null || factoryName.trim().isEmpty()) { ra.addFlashAttribute("error", "商家名称不能为空"); return "redirect:/admin/saas/factories"; }
        if (loginAccount != null && !loginAccount.trim().isEmpty() && !loginAccount.trim().matches("^[a-zA-Z0-9_\\-]{3,64}$")) {
            ra.addFlashAttribute("error", "登录账号仅支持字母数字下划线中划线，3-64位"); return "redirect:/admin/saas/factories";
        }
        String domain = bindDomain == null ? "" : bindDomain.trim().toLowerCase();
        if (!domain.isEmpty() && !isValidDomain(domain)) { ra.addFlashAttribute("error", "绑定域名格式不合法"); return "redirect:/admin/saas/factories"; }
        if (!domain.isEmpty() && factoryRepo.findByBindDomain(domain).isPresent()) {
            ra.addFlashAttribute("error", "该域名已被其他商家绑定"); return "redirect:/admin/saas/factories";
        }
        String acc = ensureLoginAccount(loginAccount, factoryName, null);
        if (factoryRepo.findByLoginAccount(acc).isPresent()) { ra.addFlashAttribute("error", "登录账号已被占用"); return "redirect:/admin/saas/factories"; }
        String pwd = (loginPwd != null && !loginPwd.isBlank()) ? loginPwd : generateRandomPassword(10);

        // 2. 写商家表
        Factory f = new Factory();
        f.setFactoryName(factoryName.trim());
        f.setMerchantName(factoryName.trim());
        f.setContactPerson(contactPerson);
        f.setPhone(phone);
        f.setLevel(level != null ? level : "B");
        f.setStatus("ACTIVE");
        f.setCreatedAt(LocalDateTime.now());
        f.setUpdatedAt(LocalDateTime.now());
        f.setLoginAccount(acc);
        f.setLoginPwd(passwordEncoder.encode(pwd));
        f.setBindDomain(domain.isEmpty() ? null : domain);
        f.setDomainStatus(domain.isEmpty() ? 0 : 1);
        factoryRepo.save(f);

        // 3. 同步默认 Site
        Site site = new Site();
        site.setSiteName(factoryName);
        site.setDomain(domain.isEmpty() ? (acc + ".lenscabin.com") : domain);
        site.setFactoryId(f.getId());
        site.setStoreId(0L);
        site.setStatus("ACTIVE");
        site.setCreatedAt(LocalDateTime.now());
        site.setUpdatedAt(LocalDateTime.now());
        siteRepo.save(site);

        // 4. 同步 FACTORY_ADMIN 账号
        User admin = new User();
        admin.setSiteId(site.getId());
        admin.setUsername(acc);
        admin.setPassword(passwordEncoder.encode(pwd));
        admin.setRole("FACTORY_ADMIN");
        admin.setStatus("ACTIVE");
        admin.setPhone(phone);
        admin.setCreatedAt(LocalDateTime.now());
        admin.setUpdatedAt(LocalDateTime.now());
        userRepo.save(admin);

        // 5. 审计
        AuditLogger.audit(AuditLogger.Module.SAAS, "factory.create",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "factory", String.valueOf(f.getId()),
                null, "{\"name\":\"" + factoryName + "\",\"account\":\"" + acc + "\",\"domain\":\"" + (domain.isEmpty()?"":domain) + "\"}");

        ra.addFlashAttribute("generatedAccount", acc);
        ra.addFlashAttribute("generatedPassword", pwd);
        ra.addFlashAttribute("generatedDomain", domain.isEmpty() ? null : domain);
        String msg = "商家创建成功；账号：" + acc + "，初始密码：" + pwd;
        if (!domain.isEmpty()) msg += "，绑定域名：" + domain;
        msg += "（请安全交给商家）";
        ra.addFlashAttribute("success", msg);
        return "redirect:/admin/saas/factories";
    }

    private String ensureLoginAccount(String requested, String factoryName, Long factoryId) {
        if (requested != null && !requested.isBlank()) return requested.trim();
        String base = (factoryName == null ? "factory" : factoryName).toLowerCase().replaceAll("[^a-z0-9]", "");
        if (base.isEmpty()) base = "factory";
        String candidate = base;
        int n = 1;
        while (factoryRepo.findByLoginAccount(candidate).isPresent()) { n++; candidate = base + n; }
        return candidate;
    }

    private boolean isValidDomain(String d) {
        if (d == null) return true;
        d = d.trim();
        if (d.isEmpty()) return true;
        java.util.regex.Pattern ptn = java.util.regex.Pattern.compile("^[a-zA-Z0-9]([a-zA-Z0-9-]{0,61}[a-zA-Z0-9])?(\\.[a-zA-Z]{2,})+$");
        return ptn.matcher(d).matches();
    }

    private String generateRandomPassword(int len) {
        String chars = "abcdefghjkmnpqrstuvwxyzABCDEFGHJKMNPQRSTUVWXYZ23456789";
        java.security.SecureRandom rnd = new java.security.SecureRandom();
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < len; i++) {
            sb.append(chars.charAt(rnd.nextInt(chars.length())));
        }
        return sb.toString();
    }


    /**
     * 为已有商家开通/重置商家后台登录账号（FACTORY_ADMIN）。
     * 若已存在账号则重置密码（随机10位）；不存在则创建。
     * 2026-08-04 整改：原 SaaS 仅支持新建商家时创建账号，已存在商家无账号入口。
     */
    @PostMapping("/factories/{id}/admin/reset")
    public String resetFactoryAdmin(@PathVariable Long id, RedirectAttributes ra) {
        Factory f = factoryRepo.findById(id).orElse(null);
        if (f == null) {
            ra.addFlashAttribute("error", "商家不存在");
            return "redirect:/admin/saas/factories";
        }
        // 查找该商家已有 Site（factory_id 匹配）
        java.util.List<Site> sites = new java.util.ArrayList<>();
        for (Site s : siteRepo.findAll()) {
            if (id.equals(s.getFactoryId())) sites.add(s);
        }
        Long siteId = sites.isEmpty() ? 1L : sites.get(0).getId();

        User admin = null;
        for (User u : userRepo.findAll()) {
            if (siteId.equals(u.getSiteId()) && "FACTORY_ADMIN".equals(u.getRole())) {
                admin = u; break;
            }
        }
        String newPwd = generateRandomPassword(10);

        if (admin == null) {
            admin = new User();
            admin.setSiteId(siteId);
            admin.setUsername("factory_admin_" + f.getId());
            admin.setRole("FACTORY_ADMIN");
            admin.setStatus("ACTIVE");
            admin.setPhone(f.getPhone());
            admin.setCreatedAt(LocalDateTime.now());
        }
        admin.setPassword(passwordEncoder.encode(newPwd));
        admin.setUpdatedAt(LocalDateTime.now());
        userRepo.save(admin);

        AuditLogger.audit(AuditLogger.Module.SAAS, "factory.admin.reset",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "user", String.valueOf(admin.getId()),
                (int) 0,
                "{\"factoryId\":\"" + f.getId() + "\",\"siteId\":\"" + siteId + "\",\"username\":\"" + admin.getUsername() + "\"}");

        ra.addFlashAttribute("success",
                "商家后台账号已" + (admin.getCreatedAt() != null && admin.getId() != null && admin.getUpdatedAt().equals(admin.getCreatedAt()) ? "开通" : "重置") +
                "！账号：" + admin.getUsername() + "，新密码：" + newPwd + "（请安全转交给商家）");
        return "redirect:/admin/saas/factories";
    }

    @PostMapping("/factories/status/{id}")
    public String toggleFactory(@PathVariable Long id, @RequestParam String status, RedirectAttributes ra) {
        Factory f = factoryRepo.findById(id).orElse(null);
        if (f != null) {
            String oldStatus = f.getStatus();
            f.setStatus(status);
            factoryRepo.save(f);
            AuditLogger.audit(AuditLogger.Module.SAAS, "factory.status",
                    SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                    AuditLogger.Result.SUCCESS, null, "factory", String.valueOf(id),
                null, "{\"oldStatus\":\"" + oldStatus + "\",\"newStatus\":\"" + status + "\"}");
        }
        ra.addFlashAttribute("success", "状态已更新");
        return "redirect:/admin/saas/factories";
    }


    /**
     * 删除商家（级联清理关联数据）。
     * 2026-08-06 reasonix 新增：删除 lc_factory 及其所有关联数据。
     * 删除范围（按依赖关系先子后父）：
     *   store级: StoreStaff/StoreQuotaX/QuotaConsumption/StoreMember/StoreFrameInventory/
     *            StoreInventory(+Log)/PurchaseOrder/PurchasePayment/StoreRefund/StoreReturnOrder/
     *            StoreRepairOrder/StoreAppointment/StoreFollowup/StoreNotification/StoreNotify/
     *            StorePromotion/StoreOnlineShop/StoreDecoration/StoreContent/StoreRolePermission/
     *            StoreShift/StoreWechatConfig/StoreQuotaPurchase
     *   site级:  SiteUser/SiteBalance/SitePayConfig
     *   factory级: Site/QuotaPurchase/WholesaleQuotaTryon/WholesaleQuotaModel/StoreQuotaPricing
     */
    @PostMapping("/factories/delete/{id}")
    @Transactional
    public String deleteFactory(@PathVariable Long id, RedirectAttributes ra) {
        Factory f = factoryRepo.findById(id).orElse(null);
        if (f == null) {
            ra.addFlashAttribute("error", "商家不存在");
            return "redirect:/admin/saas/factories";
        }
        String name = f.getFactoryName();
        Long factoryId = f.getId();

        List<Store> stores = storeRepo.findByFactoryId(factoryId);
        List<Long> storeIds = new ArrayList<>();
        for (Store s : stores) storeIds.add(s.getId());

        List<Long> siteIds = new ArrayList<>();
        for (Site s : siteRepo.findAll()) {
            if (factoryId.equals(s.getFactoryId())) siteIds.add(s.getId());
        }

        // store 级删除（JPQL 批量，storeIds 可能为空需判断）
        if (!storeIds.isEmpty()) {
            String in = "(" + joinIds(storeIds) + ")";
            exec("DELETE FROM StoreStaff s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreQuotaTryon s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreQuotaModel s WHERE s.storeId IN " + in);
            exec("DELETE FROM QuotaConsumption s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreMember s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreFrameInventory s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreInventory s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreInventoryLog s WHERE s.storeId IN " + in);
            exec("DELETE FROM PurchaseOrder s WHERE s.storeId IN " + in);
            exec("DELETE FROM PurchasePayment s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreRefund s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreReturnOrder s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreRepairOrder s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreAppointment s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreFollowup s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreNotification s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreNotify s WHERE s.storeId IN " + in);
            exec("DELETE FROM StorePromotion s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreOnlineShop s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreDecoration s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreContent s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreRolePermission s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreShift s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreWechatConfig s WHERE s.storeId IN " + in);
            exec("DELETE FROM StoreQuotaPurchase s WHERE s.storeId IN " + in);
            for (Store s : stores) storeRepo.delete(s);
        }

        // site 级删除
        if (!siteIds.isEmpty()) {
            String in = "(" + joinIds(siteIds) + ")";
            exec("DELETE FROM SiteUser s WHERE s.siteId IN " + in);
            exec("DELETE FROM SiteBalance s WHERE s.siteId IN " + in);
            exec("DELETE FROM SitePayConfig s WHERE s.siteId IN " + in);
            for (Site s : siteRepo.findAll()) {
                if (factoryId.equals(s.getFactoryId())) siteRepo.delete(s);
            }
        }

        // factory 级删除
        exec("DELETE FROM QuotaPurchase s WHERE s.factoryId = " + factoryId);
        exec("DELETE FROM WholesaleQuotaTryon s WHERE s.factoryId = " + factoryId);
        exec("DELETE FROM WholesaleQuotaModel s WHERE s.factoryId = " + factoryId);
        exec("DELETE FROM StoreQuotaPricing s WHERE s.factoryId = " + factoryId);
        exec("DELETE FROM QuotaConsumption s WHERE s.factoryId = " + factoryId);
        factoryRepo.delete(f);

        AuditLogger.audit(AuditLogger.Module.SAAS, "factory.delete",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "factory", String.valueOf(id), null,
                "{\"name\":\"" + name + "\",\"stores\":" + storeIds.size() + ",\"sites\":" + siteIds.size() + "}");
        ra.addFlashAttribute("success", "商家[" + name + "]已删除（门店" + storeIds.size() + "家，站点" + siteIds.size() + "个，关联数据已清理）");
        return "redirect:/admin/saas/factories";
    }

    private void exec(String jpql) {
        Query q = em.createQuery(jpql);
        q.executeUpdate();
    }

    private String joinIds(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (Long i : ids) { if (sb.length() > 0) sb.append(","); sb.append(i); }
        return sb.toString();
    }


    @PostMapping("/factories/{id}/admin/update-account")
    public String updateFactoryAccount(@PathVariable Long id,
                                       @RequestParam String loginAccount,
                                       RedirectAttributes ra) {
        Factory f = factoryRepo.findById(id).orElse(null);
        if (f == null) { ra.addFlashAttribute("error", "商家不存在"); return "redirect:/admin/saas/factories"; }
        if (loginAccount == null || loginAccount.trim().isEmpty()) { ra.addFlashAttribute("error", "登录账号不能为空"); return "redirect:/admin/saas/factories"; }
        String acc = loginAccount.trim();
        if (!acc.matches("^[a-zA-Z0-9_\\-]{3,64}$")) { ra.addFlashAttribute("error", "账号仅支持字母数字下划线中划线，3-64位"); return "redirect:/admin/saas/factories"; }
        var dup = factoryRepo.findByLoginAccount(acc).orElse(null);
        if (dup != null && !dup.getId().equals(id)) { ra.addFlashAttribute("error", "账号已被占用"); return "redirect:/admin/saas/factories"; }
        // 2026-08-06 reasonix: 真正登录账号是 lc_site_user(FACTORY_ADMIN)，修改需同步 + 全局查重
        List<Site> sites = siteRepo.findByFactoryId(id);
        Long mySiteId = sites.isEmpty() ? null : sites.get(0).getId();
        var dupUser = userRepo.findFirstByUsernameAndRole(acc, "FACTORY_ADMIN");
        if (dupUser.isPresent() && (mySiteId == null || !mySiteId.equals(dupUser.get().getSiteId()))) {
            ra.addFlashAttribute("error", "账号已被其他商家占用"); return "redirect:/admin/saas/factories";
        }
        f.setLoginAccount(acc);
        factoryRepo.save(f);
        if (mySiteId != null) {
            userRepo.findFirstBySiteIdAndRole(mySiteId, "FACTORY_ADMIN").ifPresent(admin -> {
                admin.setUsername(acc);
                userRepo.save(admin);
            });
        }
        AuditLogger.audit(AuditLogger.Module.SAAS, "factory.admin.updateAccount",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "factory", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", "商家后台登录账号已更新为：" + acc);
        return "redirect:/admin/saas/factories";
    }

    @PostMapping("/factories/{id}/admin/update-password")
    public String updateFactoryPassword(@PathVariable Long id,
                                        @RequestParam(required = false) String newPassword,
                                        RedirectAttributes ra) {
        Factory f = factoryRepo.findById(id).orElse(null);
        if (f == null) { ra.addFlashAttribute("error", "商家不存在"); return "redirect:/admin/saas/factories"; }
        String pwd = (newPassword != null && !newPassword.isBlank()) ? newPassword : generateRandomPassword(10);
        String enc = passwordEncoder.encode(pwd);
        f.setLoginPwd(enc);
        factoryRepo.save(f);
        // 2026-08-06 reasonix: 同步真正登录密码(lc_site_user FACTORY_ADMIN)
        List<Site> sites = siteRepo.findByFactoryId(id);
        if (!sites.isEmpty()) {
            userRepo.findFirstBySiteIdAndRole(sites.get(0).getId(), "FACTORY_ADMIN")
                .ifPresent(admin -> { admin.setPassword(enc); userRepo.save(admin); });
        }
        AuditLogger.audit(AuditLogger.Module.SAAS, "factory.admin.updatePassword",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "factory", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", "新密码已生成（仅本次显示）：" + pwd);
        return "redirect:/admin/saas/factories";
    }

    @PostMapping("/factories/{id}/domain")
    public String updateFactoryDomain(@PathVariable Long id,
                                      @RequestParam(required = false) String bindDomain,
                                      RedirectAttributes ra) {
        Factory f = factoryRepo.findById(id).orElse(null);
        if (f == null) { ra.addFlashAttribute("error", "商家不存在"); return "redirect:/admin/saas/factories"; }
        String domain = bindDomain == null ? "" : bindDomain.trim().toLowerCase();
        if (domain.isEmpty()) {
            f.setBindDomain(null); f.setDomainStatus(0);
        } else {
            if (!isValidDomain(domain)) { ra.addFlashAttribute("error", "域名格式不合法"); return "redirect:/admin/saas/factories"; }
            var dup2 = factoryRepo.findByBindDomain(domain).orElse(null);
            if (dup2 != null && !dup2.getId().equals(id)) { ra.addFlashAttribute("error", "域名已被其他商家绑定"); return "redirect:/admin/saas/factories"; }
            f.setBindDomain(domain); f.setDomainStatus(1);
        }
        factoryRepo.save(f);
        AuditLogger.audit(AuditLogger.Module.SAAS, "factory.domain.update",
                SessionUtils.currentUserId(), SessionUtils.currentUsername(),
                AuditLogger.Result.SUCCESS, null, "factory", String.valueOf(id), null, null);
        ra.addFlashAttribute("success", domain.isEmpty() ? "已解绑域名" : ("域名已绑定：" + domain));
        return "redirect:/admin/saas/factories";
    }

    @GetMapping("/logs")
    public String logs(@RequestParam(required = false) String module, Model model) {
        List<AuditLog> logs;
        if (module != null && !module.isEmpty()) {
            logs = auditLogRepo.findByModuleOrderByCreateTimeDesc(module);
        } else {
            logs = auditLogRepo.findTop100ByOrderByCreateTimeDesc();
        }
        model.addAttribute("logs", logs);
        model.addAttribute("module", module);
        // 指标卡：口径为当前查询范围（按所选模块查询）内的全部审计日志
        long successCount = 0;
        Set<String> logModules = new LinkedHashSet<>();
        for (AuditLog l : logs) {
            if ("SUCCESS".equalsIgnoreCase(l.getResult())) {
                successCount++;
            }
            if (l.getModule() != null && !l.getModule().isEmpty()) {
                logModules.add(l.getModule());
            }
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("日志条数", logs.size()),
                ListStats.stat("成功", successCount, "ok"),
                ListStats.stat("失败", logs.size() - successCount, logs.size() - successCount > 0 ? "danger" : ""),
                ListStats.stat("涉及模块", logModules.size(), "accent"),
                ListStats.stat("当前筛选", (module == null || module.isEmpty()) ? "全部" : module, "")
        ));
        model.addAttribute("pageTitle", "操作日志");
        return "admin/saas-logs";
    }
}
