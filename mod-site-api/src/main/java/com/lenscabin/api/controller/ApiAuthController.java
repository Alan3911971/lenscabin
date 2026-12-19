package com.lenscabin.api.controller;

import com.lenscabin.common.audit.AuditLogger;
import com.lenscabin.common.audit.LoginFailCheckService;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.api.service.SiteTokenService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;

/**
 * C端用户登录/注册
 * <p>2026-08-03 加固：BCrypt校验（已有）+ 失败计数 + 锁定 + 审计日志</p>
 *
 * @author Hermes
 */
@RestController
@RequestMapping("/api/v1/auth")
public class ApiAuthController {

    private final UserRepository userRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final LoginFailCheckService loginFailCheckService;
    private final SiteTokenService siteTokenService;
    private final BCryptPasswordEncoder encoder = new BCryptPasswordEncoder();

    public ApiAuthController(UserRepository userRepo, StoreMemberRepository storeMemberRepo,
                             LoginFailCheckService loginFailCheckService,
                             SiteTokenService siteTokenService) {
        this.userRepo = userRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.loginFailCheckService = loginFailCheckService;
        this.siteTokenService = siteTokenService;
    }

    @PostMapping("/login")
    public ResponseEntity<Map<String, Object>> login(@RequestBody Map<String, String> body,
                                                     HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        String username = body.get("username");
        String password = body.get("password");
        String ip = getIp(request);
        long startMs = System.currentTimeMillis();

        if (username == null || password == null) {
            r.put("success", false); r.put("error", "缺少参数");
            return ResponseEntity.badRequest().body(r);
        }

        // 1. 锁定检查
        if (loginFailCheckService.isLockedByUsername(username)) {
            long rem = loginFailCheckService.getLockRemainingMinutes(username);
            AuditLogger.audit(AuditLogger.Module.SITE, "user.login", null, username,
                    AuditLogger.Result.FAIL, "账号已锁定剩余" + rem + "分钟",
                    null, null, (int)(System.currentTimeMillis()-startMs), null);
            r.put("success", false); r.put("error", "登录失败次数过多，账号已锁定，请" + rem + "分钟后重试");
            return ResponseEntity.ok(r);
        }

        // 2. 用户不存在
        var userOpt = userRepo.findByUsername(username);
        if (userOpt.isEmpty()) {
            boolean locked = loginFailCheckService.recordFail("SITE", username, ip);
            String reason = locked ? "用户不存在且已触发锁定30分钟" : "用户不存在";
            AuditLogger.audit(AuditLogger.Module.SITE, "user.login", null, username,
                    AuditLogger.Result.FAIL, reason, null, null,
                    (int)(System.currentTimeMillis()-startMs), null);
            r.put("success", false); r.put("error", "用户名或密码错误");
            return ResponseEntity.ok(r);
        }

        User user = userOpt.get();
        // 3. 密码校验
        if (!encoder.matches(password, user.getPassword())) {
            boolean locked = loginFailCheckService.recordFail("SITE", username, ip);
            String reason = locked ? "密码错误，账号已锁定30分钟" : "密码错误";
            AuditLogger.audit(AuditLogger.Module.SITE, "user.login", null, username,
                    AuditLogger.Result.FAIL, reason, "user", String.valueOf(user.getId()),
                    (int)(System.currentTimeMillis()-startMs), null);
            r.put("success", false); r.put("error", "用户名或密码错误");
            return ResponseEntity.ok(r);
        }

        // 4. 账号状态
        if (!"ACTIVE".equals(user.getStatus())) {
            AuditLogger.audit(AuditLogger.Module.SITE, "user.login", user.getId(), username,
                    AuditLogger.Result.FAIL, "账号已禁用", "user", String.valueOf(user.getId()),
                    (int)(System.currentTimeMillis()-startMs), null);
            r.put("success", false); r.put("error", "账号已禁用");
            return ResponseEntity.ok(r);
        }

        // 5. 成功
        loginFailCheckService.clearFail(username, ip);
        AuditLogger.audit(AuditLogger.Module.SITE, "user.login", user.getId(), username,
                AuditLogger.Result.SUCCESS, null, "user", String.valueOf(user.getId()),
                (int)(System.currentTimeMillis()-startMs), null);
        r.put("success", true); r.put("userId", user.getId());
        r.put("username", user.getUsername()); r.put("role", user.getRole());
        // 2026-10-21：签发带签名 token（PC login.html 原来拿不到 token 只好存 demo_ 假 token，导致 /auth/me 恒 401）
        r.put("token", siteTokenService.issue(user.getId()));
        return ResponseEntity.ok(r);
    }

    @PostMapping("/register")
    public ResponseEntity<Map<String, Object>> register(@RequestBody Map<String, String> body,
                                                        HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        String username = body.get("username");
        String password = body.get("password");
        String ip = getIp(request);
        if (username == null || password == null) {
            r.put("success", false); r.put("error", "缺少参数");
            return ResponseEntity.badRequest().body(r);
        }
        if (userRepo.findByUsername(username).isPresent()) {
            AuditLogger.audit(AuditLogger.Module.SITE, "user.register", null, username,
                    AuditLogger.Result.FAIL, "用户名已存在", null, null, null, null);
            r.put("success", false); r.put("error", "用户名已存在");
            return ResponseEntity.ok(r);
        }
        // LC-DU-001: 手机号唯一性校验，防止同一手机号重复注册
        String phone = body.get("phone");
        if (phone != null && !phone.isBlank() && userRepo.findByPhone(phone).isPresent()) {
            AuditLogger.audit(AuditLogger.Module.SITE, "user.register", null, username,
                    AuditLogger.Result.FAIL, "手机号已被注册", null, null, null, null);
            r.put("success", false); r.put("error", "手机号已被注册");
            return ResponseEntity.ok(r);
        }
        User user = new User();
        user.setSiteId(1L); user.setUsername(username);
        user.setPassword(encoder.encode(password));
        user.setPhone(phone); user.setRole("USER");
        user.setStatus("ACTIVE"); user.setCreatedAt(LocalDateTime.now());
        userRepo.save(user);
        // MEMBER-FULL-001: 注册时若带门店上下文 upsert 门店会员 (channel=ONLINE)
        try {
            String storeIdStr = body.get("storeId");
            if (storeIdStr != null && !storeIdStr.isBlank()) {
                Long storeId = Long.valueOf(storeIdStr.trim());
                StoreMember sm = storeMemberRepo.findByStoreIdAndUserId(storeId, user.getId()).orElse(null);
                if (sm == null) {
                    sm = new StoreMember();
                    sm.setStoreId(storeId);
                    sm.setUserId(user.getId());
                    sm.setChannel("ONLINE");
                    sm.setName(username);
                    sm.setPhone(body.get("phone"));
                    sm.setStatus("ACTIVE");
                    sm.setLastVisitAt(LocalDateTime.now());
                    storeMemberRepo.save(sm);
                }
            }
        } catch (Exception ignored) {
            // upsert 失败不影响注册主流程
        }
        AuditLogger.audit(AuditLogger.Module.SITE, "user.register", user.getId(), username,
                AuditLogger.Result.SUCCESS, null, "user", String.valueOf(user.getId()),
                null, null);
        r.put("success", true); r.put("userId", user.getId());
        r.put("username", user.getUsername());
        // 2026-10-21：注册即签发带签名 token，前端不再需要自拼
        r.put("token", siteTokenService.issue(user.getId()));
        return ResponseEntity.ok(r);
    }


    /**
     * 会员忘记密码 - 双因子重置（用户名 + 手机号）
     * <p>v1 无短信服务：手机号作为第二因子；v2 扩展点：在此接入短信验证码（生成-校验）后再放行。</p>
     * 请求: {"username":"...", "phone":"...", "newPassword":"..."}
     * 响应: {"success":true, "message":"密码重置成功"} | {"success":false, "error":"..."}
     */
    @PostMapping("/forgot-password")
    public ResponseEntity<Map<String, Object>> forgotPassword(@RequestBody Map<String, String> body,
                                                              HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        String username = body.get("username");
        String phone = body.get("phone");
        String newPassword = body.get("newPassword");
        String ip = getIp(request);

        // 1. 参数校验：三项必填，密码强度不少于 6 位
        if (username == null || username.isBlank()
                || phone == null || phone.isBlank()
                || newPassword == null || newPassword.length() < 6) {
            r.put("success", false);
            r.put("error", "参数错误：username/phone/newPassword 必填，新密码不少于 6 位");
            return ResponseEntity.badRequest().body(r);
        }

        // 2. 防爆破：同登录阈值（5 次失败锁定 30 分钟）
        if (loginFailCheckService.isLockedByUsername(username)) {
            long rem = loginFailCheckService.getLockRemainingMinutes(username);
            AuditLogger.audit(AuditLogger.Module.SITE, "user.reset-password", null, username,
                    AuditLogger.Result.FAIL, "账号已锁定剩余" + rem + "分钟", null, null, null, null);
            r.put("success", false);
            r.put("error", "操作过于频繁，账号已锁定，请" + rem + "分钟后重试");
            return ResponseEntity.ok(r);
        }

        // 3. 用户名存在校验
        var userOpt = userRepo.findByUsername(username);
        if (userOpt.isEmpty()) {
            loginFailCheckService.recordFail("SITE", username, ip);
            AuditLogger.audit(AuditLogger.Module.SITE, "user.reset-password", null, username,
                    AuditLogger.Result.FAIL, "用户不存在", null, null, null, null);
            r.put("success", false);
            r.put("error", "用户名或手机号不匹配");
            return ResponseEntity.ok(r);
        }
        User user = userOpt.get();

        // 4. 手机号匹配校验（未绑定手机号明确报错）
        String boundPhone = user.getPhone();
        if (boundPhone == null || boundPhone.isBlank()) {
            AuditLogger.audit(AuditLogger.Module.SITE, "user.reset-password", user.getId(), username,
                    AuditLogger.Result.FAIL, "账号未绑定手机号，无法重置密码", "user", String.valueOf(user.getId()), null, null);
            r.put("success", false);
            r.put("error", "该账号未绑定手机号，无法通过此方式重置密码");
            return ResponseEntity.ok(r);
        }
        if (!boundPhone.equals(phone.trim())) {
            boolean locked = loginFailCheckService.recordFail("SITE", username, ip);
            String reason = locked ? "手机号不匹配且已触发锁定30分钟" : "手机号不匹配";
            AuditLogger.audit(AuditLogger.Module.SITE, "user.reset-password", user.getId(), username,
                    AuditLogger.Result.FAIL, reason, "user", String.valueOf(user.getId()), null, null);
            r.put("success", false);
            r.put("error", "用户名或手机号不匹配");
            return ResponseEntity.ok(r);
        }

        // 5. BCrypt 更新密码
        user.setPassword(encoder.encode(newPassword));
        userRepo.save(user);

        // 6. 清失败计数 + 审计成功
        loginFailCheckService.clearFail(username, ip);
        AuditLogger.audit(AuditLogger.Module.SITE, "user.reset-password", user.getId(), username,
                AuditLogger.Result.SUCCESS, null, "user", String.valueOf(user.getId()), null, null);
        r.put("success", true);
        r.put("message", "密码重置成功");
        return ResponseEntity.ok(r);
    }

    @GetMapping("/profile")
    public ResponseEntity<Map<String, Object>> profile(@RequestParam Long userId) {
        Map<String, Object> r = new HashMap<>();
        var opt = userRepo.findById(userId);
        if (opt.isEmpty()) { r.put("success", false); r.put("error", "用户不存在"); return ResponseEntity.ok(r); }
        User u = opt.get();
        r.put("success", true); r.put("id", u.getId());
        r.put("username", u.getUsername());
        r.put("phone", u.getPhone() != null ? maskPhone(u.getPhone()) : "");
        r.put("email", u.getEmail() != null ? u.getEmail() : "");
        r.put("avatar", u.getAvatar() != null ? u.getAvatar() : "");
        r.put("role", u.getRole());
        r.put("createdAt", u.getCreatedAt() != null ? u.getCreatedAt().toString() : "");
        return ResponseEntity.ok(r);
    }

    /**
     * 会员中心 - 当前登录用户信息（从token解析userId）
     * <p>token格式：site_{userId}_{timestamp}，从Authorization头或token参数获取</p>
     */
    @GetMapping("/me")
    public ResponseEntity<Map<String, Object>> me(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        var opt = userRepo.findById(userId);
        if (opt.isEmpty()) { r.put("success", false); r.put("error", "用户不存在"); return ResponseEntity.status(401).body(r); }
        User u = opt.get();
        r.put("success", true); r.put("id", u.getId());
        r.put("username", u.getUsername());
        r.put("phone", u.getPhone() != null ? u.getPhone() : "");
        r.put("email", u.getEmail() != null ? u.getEmail() : "");
        r.put("avatar", u.getAvatar() != null ? u.getAvatar() : "");
        r.put("role", u.getRole());
        r.put("createdAt", u.getCreatedAt() != null ? u.getCreatedAt().toString() : "");
        // MEMBER-SYNC-001: 附带关联门店会员数据（lc_store_member，经 userId 关联），供 PC 会员中心展示
        // 昵称三级：后台顾客姓名(name) → 微信昵称(nickname) → 前端尾号兜底；原字段全部保留，纯增量
        try {
            List<StoreMember> members = storeMemberRepo.findByUserId(userId);
            if (!members.isEmpty()) {
                StoreMember sm = members.get(0);
                // MEMBER-NAME-003：name 只吐真名，占位串（LensCabin会员XXXX/未命名顾客）视为空，
                // 让前端三级降级正常落到 nickname，而不是把兜底串当人名显示
                r.put("name", MemberNames.realNameOrEmpty(sm));
                r.put("nickname", sm.getWechatNickname() != null ? sm.getWechatNickname() : "");
                r.put("memberId", sm.getId());
                r.put("storeId", sm.getStoreId());
                r.put("points", sm.getPoints() != null ? sm.getPoints() : 0);
                r.put("memberLevel", sm.getMemberLevel());
                // lc_user 未绑手机号时，用会员表手机号兜底（PC 会员中心原显示"未绑定手机"）
                if ((u.getPhone() == null || u.getPhone().isBlank())
                        && sm.getPhone() != null && !sm.getPhone().isBlank()) {
                    r.put("phone", sm.getPhone());
                }
            }
        } catch (Exception ignored) {
            // 会员关联查询失败不影响主返回
        }
        return ResponseEntity.ok(r);
    }

    /**
     * 从请求中解析 userId。
     *
     * <p><b>2026-10-21 加固（G3）：</b>原来只 {@code split("_")} 取第 2 段，不校验签名也不校验过期，
     * 任何登录过的人都能伪造任意 userId 冒用身份。现分两路：
     * <ul>
     *   <li><b>新格式</b> {@code site_{userId}_{ts}_{sig}}（4 段）：走 {@link SiteTokenService#verify} 校验签名 + 30 天过期</li>
     *   <li><b>旧格式</b> {@code site_{userId}_{timestamp}}（3 段，无签名）：兼容期内放行并记 WARN；
     *       配置 {@code site.token.strict=true} 后直接拒绝</li>
     * </ul>
     * 方法签名保持 {@code public static}，12 处调用方零改动。
     */
    public static Long resolveUserId(HttpServletRequest request) {
        String token = request.getHeader("Authorization");
        if (token == null || token.isBlank()) {
            token = request.getParameter("token");
        }
        if (token == null || token.isBlank()) return null;
        if (token.startsWith("Bearer ")) token = token.substring(7).trim();
        if (!token.startsWith("site_")) return null;

        SiteTokenService svc = SiteTokenService.instance();

        // ---- 新格式：4 段带签名 ----
        if (svc != null && svc.isSignedFormat(token)) {
            return svc.verify(token);
        }

        // ---- 旧格式：3 段无签名（兼容期）----
        String[] parts = token.split("_");
        if (parts.length < 3) return null;
        Long legacyUserId;
        try {
            legacyUserId = Long.valueOf(parts[1]);
        } catch (NumberFormatException e) {
            return null;
        }
        if (svc != null) {
            if (svc.isStrict()) {
                // 切换后旧格式一律拒绝
                return null;
            }
            svc.warnLegacy(token, legacyUserId);
        }
        return legacyUserId;
    }

    /** 手机号脱敏：138****1234 */
    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return "****";
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }

    private String getIp(HttpServletRequest req) {
        String xff = req.getHeader("X-Forwarded-For");
        if (xff != null && !xff.isEmpty()) return xff.split(",")[0].trim();
        String rip = req.getHeader("X-Real-IP");
        if (rip != null && !rip.isEmpty()) return rip;
        return req.getRemoteAddr();
    }
}