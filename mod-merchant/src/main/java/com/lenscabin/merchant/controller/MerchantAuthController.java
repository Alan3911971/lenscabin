package com.lenscabin.merchant.controller;

import com.lenscabin.common.audit.AuditLogger;
import com.lenscabin.common.audit.LoginFailCheckService;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.entity.Site;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.ui.Model;

import java.util.List;
import java.util.Optional;

/**
 * 商家后台 — 登录/退出
 * <p>2026-08-04 账号体系整改：
 * 1) 仅接受 FACTORY_ADMIN（商家管理员，SaaS后台开通）与 StoreStaff MANAGER（门店店长/管理员，商家后台授权）；
 * 2) 拒绝 ADMIN 演示角色直登商家后台；
 * 3) 修复员工查询：按 username+storeId 单查，去掉全表扫描。</p>
 */
@Slf4j
@Controller
@RequestMapping("/merchant")
public class MerchantAuthController {

    private final StoreStaffRepository staffRepository;
    private final UserRepository userRepository;
    private final FactoryRepository factoryRepository;
    private final SiteRepository siteRepository;
    private final StoreRepository storeRepository;
    private final LoginFailCheckService loginFailCheckService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public MerchantAuthController(StoreStaffRepository staffRepository,
                                  UserRepository userRepository,
                                  FactoryRepository factoryRepository,
                                  SiteRepository siteRepository,
                                  StoreRepository storeRepository,
                                  LoginFailCheckService loginFailCheckService) {
        this.staffRepository = staffRepository;
        this.userRepository = userRepository;
        this.factoryRepository = factoryRepository;
        this.siteRepository = siteRepository;
        this.storeRepository = storeRepository;
        this.loginFailCheckService = loginFailCheckService;
    }

    @GetMapping("/login")
    public String loginPage(HttpServletRequest request, HttpSession session, Model model) {
        // 已登录: FACTORY_ADMIN 进商家数据大屏; 门店员工进所属门店大屏
        if (session.getAttribute("merchantUser") != null) {
            String role = (String) session.getAttribute("merchantRole");
            if ("FACTORY_ADMIN".equals(role)) {
                return "redirect:/merchant/board/fullscreen";
            } else {
                Long sid = (Long) session.getAttribute("storeId");
                if (sid != null) {
                    return "redirect:/merchant/stores/" + sid + "/fullscreen";
                }
                return "redirect:/merchant/board/fullscreen";
            }
        }
        // 按 Host 域名解析绑定商家(自定义域名直接访问对应商家后台)
        Factory hostFactory = resolveFactoryByHost(request);
        if (hostFactory != null) {
            model.addAttribute("hostFactoryName", hostFactory.getFactoryName());
            model.addAttribute("hostFactoryId", hostFactory.getId());
            model.addAttribute("hostDomain", request.getServerName());
        }
        // 2026-08-06 reasonix: 门店绑定域名 -> 门店后台入口
        Store hostStore = resolveStoreByHost(request);
        if (hostStore != null) {
            model.addAttribute("hostStoreName", hostStore.getStoreName());
            model.addAttribute("hostStoreId", hostStore.getId());
            model.addAttribute("hostDomain", request.getServerName());
        }
        return "login";
    }

    @PostMapping("/login")
    public String doLogin(@RequestParam String username,
                          @RequestParam String password,
                          @RequestParam(required = false) Long factoryId,
                          HttpServletRequest request,
                          HttpSession session,
                          Model model) {
        String ip = getClientIp(request);
        long startMs = System.currentTimeMillis();

        // 按 Host 域名解析绑定商家(自定义域名→该商家, 域名与商家一一绑定隔离)
        Factory hostFactory = resolveFactoryByHost(request);
        Long hostFactoryId = hostFactory != null ? hostFactory.getId() : null;
        // 2026-08-06 reasonix: 门店绑定域名(优先级高于商家域名, 精确到门店)
        Store hostStore = resolveStoreByHost(request);
        Long hostStoreId = hostStore != null ? hostStore.getId() : null;
        if (hostStoreId != null) {
            model.addAttribute("hostStoreName", hostStore.getStoreName());
            model.addAttribute("hostDomain", request.getServerName());
        }
        // 域名绑定优先; 无绑定域名(直接 IP/默认域名)时回退表单 factoryId 或 1
        if (hostFactoryId != null) {
            factoryId = hostFactoryId;
        } else if (factoryId == null) {
            factoryId = 1L;
        }
        if (hostFactory != null) {
            model.addAttribute("hostFactoryName", hostFactory.getFactoryName());
            model.addAttribute("hostFactoryId", hostFactory.getId());
            model.addAttribute("hostDomain", request.getServerName());
        }

        // 1. 防刷检查：是否锁定
        if (loginFailCheckService.isLockedByUsername(username)) {
            long remainingMin = loginFailCheckService.getLockRemainingMinutes(username);
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", null, username,
                    AuditLogger.Result.FAIL, "账号已锁定，剩余" + remainingMin + "分钟", null, null,
                    (int) (System.currentTimeMillis() - startMs), null);
            model.addAttribute("error", "登录失败次数过多，账号已锁定，请" + remainingMin + "分钟后重试");
            return "login";
        }

        // 2. 查账号：先按门店员工（username+storeId）单查，再查 SiteUser 的 FACTORY_ADMIN
        Long storeId = factoryId;
        Long realFactoryId = factoryId;
        boolean pwdOk = false;
        Long userId = null;
        String role = null;

        // 2.1 门店员工（门店店长/管理员 MANAGER、店员 STAFF 等由商家后台授权）
        // 按用户名单查（避免把 factoryId 误当 storeId 导致跨门店无法登录）
        Optional<StoreStaff> staffOpt = staffRepository.findByUsername(username);
        if (staffOpt.isPresent()) {
            StoreStaff s = staffOpt.get();
            if (!"ACTIVE".equals(s.getStatus())) {
                AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", s.getId(), username,
                        AuditLogger.Result.FAIL, "账号已停用", null, null,
                        (int) (System.currentTimeMillis() - startMs), null);
                model.addAttribute("error", "账号已停用，请联系商家管理员");
                return "login";
            }
            // 域名绑定隔离: 门店绑定域名命中时精确到门店; 否则按商家域名隔离
            if (hostStoreId != null) {
                if (!hostStoreId.equals(s.getStoreId())) {
                    AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", s.getId(), username,
                            AuditLogger.Result.FAIL, "账号不属于该域名门店", null, null,
                            (int) (System.currentTimeMillis() - startMs), null);
                    model.addAttribute("error", "该账号不属于当前域名绑定的门店");
                    return "login";
                }
            } else if (hostFactoryId != null && !hostFactoryId.equals(s.getStoreId() != null ? storeFactoryIdOf(s.getStoreId()) : null)) {
                AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", s.getId(), username,
                        AuditLogger.Result.FAIL, "账号不属于该域名商家", null, null,
                        (int) (System.currentTimeMillis() - startMs), null);
                model.addAttribute("error", "该账号不属于当前域名绑定的商家");
                return "login";
            }
            pwdOk = passwordEncoder.matches(password, s.getPassword());
            userId = s.getId();
            role = s.getRole();
            storeId = s.getStoreId();
        } else {
            // 2.2 商家管理员（FACTORY_ADMIN，由 SaaS 后台在商家管理中开通）
            Optional<User> factoryOpt = userRepository.findByUsername(username);
            if (factoryOpt.isPresent() && "FACTORY_ADMIN".equals(factoryOpt.get().getRole())) {
                User u = factoryOpt.get();
                if (!"ACTIVE".equals(u.getStatus())) {
                    AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", u.getId(), username,
                            AuditLogger.Result.FAIL, "账号已停用", null, null,
                            (int) (System.currentTimeMillis() - startMs), null);
                    model.addAttribute("error", "账号已停用，请联系 SaaS 平台");
                    return "login";
                }
                // 域名绑定隔离: 商家管理员必须属于该绑定域名对应的商家
                if (hostFactoryId != null) {
                    Long userFactoryId = factoryIdOfSite(u.getSiteId());
                    if (!hostFactoryId.equals(userFactoryId)) {
                        AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", u.getId(), username,
                                AuditLogger.Result.FAIL, "账号不属于该域名商家", null, null,
                                (int) (System.currentTimeMillis() - startMs), null);
                        model.addAttribute("error", "该账号不属于当前域名绑定的商家");
                        return "login";
                    }
                }
                pwdOk = passwordEncoder.matches(password, u.getPassword());
                userId = u.getId();
                role = u.getRole();
            }
            // 注意：SiteUser 的 ADMIN 演示角色不再允许直登商家后台
        }

        // 3. 校验结果
        if (pwdOk && userId != null) {
            // 成功：清失败计数 + 写会话 + 审计
            loginFailCheckService.clearFail(username, ip);
            session.setAttribute("merchantUser", username);
            session.setAttribute("merchantUserId", userId);
            session.setAttribute("factoryId", realFactoryId);
            session.setAttribute("storeId", storeId);
            session.setAttribute("merchantRole", role);
            
            // 设置门店名称
            if (storeId != null) {
                storeRepository.findById(storeId).ifPresent(store -> {
                    session.setAttribute("storeName", store.getStoreName());
                    // 2026-12-03：记录店主首次登录时间，作为门店分成 24 小时观察期的起点。
                    // 只认第一次，后续登录不覆盖；查不到就保持 null（null 时分成一律不结算）。
                    if (store.getFirstLoginAt() == null) {
                        store.setFirstLoginAt(java.time.LocalDateTime.now());
                        storeRepository.save(store);
                    }
                    // 2026-12-02：母店（同商家最早的 SELF 店）能看到全商家的门店业绩排行，
                    // 菜单按这个标记显示，避免二级分店点进去又被弹回自己门店。
                    session.setAttribute("isMasterStore",
                            com.lenscabin.merchant.config.MerchantScope.isMasterStore(storeRepository, store));
                });
            } else {
                session.removeAttribute("isMasterStore");
            }

            SessionUser su = SessionUser.of(userId, username, role, realFactoryId, storeId);
            session.setAttribute("sessionUser", su);

            AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", userId, username,
                    AuditLogger.Result.SUCCESS, null, "user", String.valueOf(userId),
                    (int) (System.currentTimeMillis() - startMs), null);
            // 按角色分流: FACTORY_ADMIN 进商家数据大屏; 门店员工进所属门店大屏
            if ("FACTORY_ADMIN".equals(role)) {
                return "redirect:/merchant/board/fullscreen";
            } else {
                return "redirect:/merchant/stores/" + storeId + "/fullscreen";
            }
        } else {
            // 失败：累计 + 可能锁定 + 审计
            boolean nowLocked = loginFailCheckService.recordFail("MERCHANT", username, ip);
            String reason = nowLocked ? "密码错误，账号已被锁定30分钟" : "密码错误";
            AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.login", null, username,
                    AuditLogger.Result.FAIL, reason, null, null,
                    (int) (System.currentTimeMillis() - startMs), null);
            model.addAttribute("error", reason);
            return "login";
        }
    }

    @GetMapping("/logout")
    public String logout(HttpServletRequest request, HttpSession session) {
        Object uid = session.getAttribute("merchantUserId");
        String uname = (String) session.getAttribute("merchantUser");
        session.invalidate();
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "user.logout",
                uid instanceof Long ? (Long) uid : null,
                uname, AuditLogger.Result.SUCCESS, null, null, null, null, null);
        return "redirect:/merchant/login";
    }

    /**
     * 按请求 Host 域名解析绑定商家。
     * 匹配 lc_factory.bind_domain; 未绑定或域名无效返回 null。
     * 2026-08-06 reasonix 新增: 自定义域名直接访问对应商家后台(域名与商家一一绑定)。
     */
    private Factory resolveFactoryByHost(HttpServletRequest request) {
        try {
            String host = request.getServerName();
            if (host == null || host.isEmpty()) return null;
            host = host.toLowerCase();
            return factoryRepository.findByBindDomain(host).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 按请求 Host 域名解析绑定门店。
     * 匹配 lc_store.bind_domain; 未绑定或域名无效返回 null。
     * 2026-08-06 reasonix 新增: 门店绑定域名直接访问对应门店后台。
     */
    private Store resolveStoreByHost(HttpServletRequest request) {
        try {
            String host = request.getServerName();
            if (host == null || host.isEmpty()) return null;
            host = host.toLowerCase();
            return storeRepository.findByBindDomain(host).orElse(null);
        } catch (Exception e) {
            return null;
        }
    }

    /** SiteUser.siteId -> Site.factoryId(商家ID); 查不到返回 null */
    private Long factoryIdOfSite(Long siteId) {
        if (siteId == null) return null;
        Site site = siteRepository.findById(siteId).orElse(null);
        return site != null ? site.getFactoryId() : null;
    }

    /** StoreStaff.storeId -> Store.factoryId(商家ID); 查不到返回 null */
    private Long storeFactoryIdOf(Long storeId) {
        if (storeId == null) return null;
        try {
            com.lenscabin.common.entity.Store store = storeRepository.findById(storeId).orElse(null);
            return store != null ? store.getFactoryId() : null;
        } catch (Exception e) {
            return null;
        }
    }

    private String getClientIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) return xff.split(",")[0].trim();
        String rip = req.getHeader("X-Real-IP");
        if (rip != null && !rip.isEmpty()) return rip;
        return req.getRemoteAddr();
    }
}