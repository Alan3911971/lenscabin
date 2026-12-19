package com.lenscabin.api.controller;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.api.service.SiteTokenService;
import com.lenscabin.saas.service.WxMpLoginService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import java.util.*;

/**
 * 手机号验证码登录 + 账号密码登录（使用统一用户表lc_user + 门店员工表lc_store_staff）
 *
 * <p>2026-11-09 起：短信验证码登录<b>停用</b>，改由门店公众号推送登录码
 * （见 {@link MpAuthController}）。本类保留 {@code /sms/*} 端点只为让旧版 App
 * 拿到一句能看懂的提示，不再发码也不再接受登录。</p>
 *
 * <p>2026-11-09 清理（P0-5 / P2-7）：内存验证码表 {@code smsCodeStore}、固定测试码
 * {@code TEST_SMS_CODE}、开关 {@code auth.sms.enabled} 以及只服务短信登录的
 * {@code findOrCreateUserByPhone()} 全部删除。容器里不再存在任何「万能码」代码路径，
 * <b>回滚口径改为「回滚 jar + 页面」，不再依赖任何配置项</b>。</p>
 */
@RestController
@RequestMapping("/api/v1/auth")
public class PhoneAuthController {

    private final UserRepository userRepository;
    private final StoreStaffRepository storeStaffRepository;
    private final SiteTokenService siteTokenService;
    private final WxMpLoginService mpLoginService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public PhoneAuthController(UserRepository userRepository, StoreStaffRepository storeStaffRepository,
                               SiteTokenService siteTokenService, WxMpLoginService mpLoginService) {
        this.userRepository = userRepository;
        this.storeStaffRepository = storeStaffRepository;
        this.siteTokenService = siteTokenService;
        this.mpLoginService = mpLoginService;
    }

    /**
     * 签发 C 端签名 token 并塞进响应（2026-10-21 G3 修复）。
     * <p>原 {@code userToken} 是 UUID 且从不在后端校验，保留不动（避免影响存量前端），
     * 新增 {@code token} 字段给升级后的客户端使用。
     */
    private void putSiteToken(Map<String, Object> r, User user) {
        if (user == null || user.getId() == null) return;
        try {
            r.put("token", siteTokenService.issue(user.getId()));
        } catch (Exception e) {
            org.slf4j.LoggerFactory.getLogger(PhoneAuthController.class)
                    .warn("签发 site token 失败 userId={}: {}", user.getId(), e.getMessage());
        }
    }

    /**
     * 发送短信验证码 —— 2026-11-09 起停用（端点保留，恒返回停用提示）。
     * 不再生成任何验证码，也不再维护内存码表。
     */
    @PostMapping("/sms/send")
    public Map<String, Object> sendSmsCode(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("smsDisabled", true);
        r.put("useMp", true);
        r.put("message", "短信验证码登录已停用，请用「公众号验证码」登录并到 /api/v1/auth/mp/send 获取验证码");
        r.put("error", "短信验证码登录已停用，请改用公众号验证码或抖音手机号一键授权");
        return r;
    }

    /**
     * 验证码登录 —— 2026-11-09 起停止走短信码（端点保留，恒返回停用提示）。
     * 历史上写死的 123456 已彻底删除，容器内不存在任何可绕过的万能码。
     */
    @PostMapping("/sms/login")
    public Map<String, Object> smsLogin(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", false);
        r.put("smsDisabled", true);
        r.put("useMp", true);
        r.put("message", "短信验证码登录已停用，请改用公众号验证码（/api/v1/auth/mp/login）");
        r.put("error", "短信验证码登录已停用，请改用公众号验证码或抖音手机号一键授权");
        return r;
    }

    /**
     * 账号密码登录（使用统一用户表lc_user，支持用户名和手机号登录）
     */
    @PostMapping("/account/login")
    public Map<String, Object> accountLogin(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            String account = body.get("account") != null ? body.get("account").toString() : "";
            String password = body.get("password") != null ? body.get("password").toString() : "";

            if (account.isEmpty()) {
                r.put("success", false);
                r.put("message", "请输入手机号或用户名");
                return r;
            }
            if (password.isEmpty()) {
                r.put("success", false);
                r.put("message", "请输入密码");
                return r;
            }

            // 查询用户（先按username查lc_user，再按phone查lc_user，最后查lc_store_staff）
            User user = null;
            Optional<User> byUsername = userRepository.findByUsername(account);
            if (byUsername.isPresent()) {
                user = byUsername.get();
            }
            if (user == null && account.matches("^1[3-9]\\d{9}$")) {
                Optional<User> byPhone = userRepository.findByPhone(account);
                if (byPhone.isPresent()) {
                    user = byPhone.get();
                }
            }

            // 如果lc_user表中找不到用户，查询lc_store_staff表（门店员工）
            StoreStaff staff = null;
            if (user == null) {
                Optional<StoreStaff> staffOpt = storeStaffRepository.findByUsername(account);
                if (staffOpt.isPresent()) {
                    staff = staffOpt.get();
                }
            }

            if (user == null && staff == null) {
                r.put("success", false);
                r.put("message", "账号不存在，请先注册或使用验证码登录");
                return r;
            }

            // 处理lc_user用户
            if (user != null) {
                // 检查状态
                if (!"ACTIVE".equals(user.getStatus())) {
                    r.put("success", false);
                    r.put("message", "账号已被禁用，请联系管理员");
                    return r;
                }

                // 用BCrypt验证密码
                if (!passwordEncoder.matches(password, user.getPassword())) {
                    r.put("success", false);
                    r.put("message", "密码错误");
                    return r;
                }

                // 构建用户信息
                Map<String, Object> userInfo = buildUserInfo(user);
                userInfo.put("username", user.getUsername() != null ? user.getUsername() : "");
                userInfo.put("email", user.getEmail() != null ? user.getEmail() : "");
                userInfo.put("role", user.getRole());
                userInfo.put("siteId", user.getSiteId());
                userInfo.put("userType", "UNIFIED_USER");

                String userToken = UUID.randomUUID().toString().replace("-", "");

                r.put("success", true);
                r.put("userToken", userToken);
                r.put("userInfo", userInfo);
                r.put("message", "登录成功");
                putSiteToken(r, user);   // 统一用户（lc_user）才发 C 端签名 token；门店员工分支不发
                return r;
            }

            // 处理lc_store_staff用户（门店员工）
            if (staff != null) {
                // 检查状态
                if (!"ACTIVE".equals(staff.getStatus())) {
                    r.put("success", false);
                    r.put("message", "账号已被禁用，请联系管理员");
                    return r;
                }

                // 用BCrypt验证密码
                if (!passwordEncoder.matches(password, staff.getPassword())) {
                    r.put("success", false);
                    r.put("message", "密码错误");
                    return r;
                }

                // 构建用户信息
                Map<String, Object> userInfo = new LinkedHashMap<>();
                userInfo.put("id", staff.getId());
                userInfo.put("username", staff.getUsername() != null ? staff.getUsername() : "");
                userInfo.put("nickname", staff.getRealName() != null ? staff.getRealName() : staff.getUsername());
                userInfo.put("phone", staff.getPhone() != null ? staff.getPhone() : "");
                userInfo.put("avatar", "");
                userInfo.put("role", staff.getRole() != null ? staff.getRole() : "STAFF");
                userInfo.put("storeId", staff.getStoreId());
                userInfo.put("userType", "STORE_STAFF");
                userInfo.put("loginTime", System.currentTimeMillis());

                String userToken = UUID.randomUUID().toString().replace("-", "");

                r.put("success", true);
                r.put("userToken", userToken);
                r.put("userInfo", userInfo);
                r.put("message", "登录成功");
                return r;
            }
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "登录失败: " + e.getMessage());
        }
        return r;
    }

    /**
     * 重置密码（通过手机号验证码）
     */
    @PostMapping("/password/reset")
    public Map<String, Object> resetPassword(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            String phone = body.get("phone") != null ? body.get("phone").toString() : "";
            String code = body.get("code") != null ? body.get("code").toString() : "";
            String newPassword = body.get("newPassword") != null ? body.get("newPassword").toString() : "";

            if (phone.isEmpty() || !phone.matches("^1[3-9]\\d{9}$")) {
                r.put("success", false);
                r.put("message", "请输入正确的手机号");
                return r;
            }
            if (code.isEmpty()) {
                r.put("success", false);
                r.put("message", "请输入验证码");
                return r;
            }
            if (newPassword.isEmpty() || newPassword.length() < 6) {
                r.put("success", false);
                r.put("message", "密码长度不能少于6位");
                return r;
            }

            /*
             * 验证码校验改走公众号通道（2026-11-09）。
             * 原来读的是内存 smsCodeStore，短信停用后那里永远是空的，必然报「请先获取验证码」。
             *
             * 2026-11-09 兜底（E4）：前端可能传 storeId:"" / "abc"，直接 Long.valueOf 会抛
             * NumberFormatException，被外层 catch 兜成「重置密码失败: For input string: ""」，
             * 文案把用户引向错误方向。这里按「非空才解析、解析失败当没传」处理，
             * 与 MpAuthController.num() 同口径，让 resolveStore 走 site_id 兜底。
             */
            Long storeId = parseStoreId(body.get("storeId"));
            Map<String, Object> ck = mpLoginService.verifyOnly(storeId, phone, code);
            if (!Boolean.TRUE.equals(ck.get("success"))) {
                r.put("success", false);
                r.put("message", ck.get("message"));
                return r;
            }

            // 加密新密码
            String encodedPassword = passwordEncoder.encode(newPassword);

            // 查询用户（先查lc_user表，再查lc_store_staff表）
            boolean updated = false;
            Optional<User> userOpt = userRepository.findByPhone(phone);
            if (userOpt.isPresent()) {
                User user = userOpt.get();
                user.setPassword(encodedPassword);
                user.setUpdatedAt(java.time.LocalDateTime.now());
                userRepository.save(user);
                updated = true;
            }

            if (!updated) {
                Optional<StoreStaff> staffOpt = storeStaffRepository.findByPhone(phone);
                if (staffOpt.isPresent()) {
                    StoreStaff staff = staffOpt.get();
                    staff.setPassword(encodedPassword);
                    storeStaffRepository.save(staff);
                    updated = true;
                }
            }

            if (!updated) {
                r.put("success", false);
                r.put("message", "该手机号未注册，请先使用验证码登录注册");
                return r;
            }

            r.put("success", true);
            r.put("message", "密码重置成功，请使用新密码登录");
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "重置密码失败: " + e.getMessage());
        }
        return r;
    }

    /**
     * 解析请求里的 storeId（2026-11-09 E4）。
     *
     * <p>空值、空白、非数字一律返回 {@code null}（视为「没传」），交给
     * {@code WxMpLoginService.resolveStore()} 按手机号的 {@code site_id} 兜底。
     * 与 {@code MpAuthController.num()} 同口径——那边早就是这么写的，
     * 这边原来直接 {@code Long.valueOf(...)}，前端传空串会抛
     * {@code NumberFormatException} 并被兜成「重置密码失败: For input string: ""」。</p>
     */
    private static Long parseStoreId(Object raw) {
        if (raw == null) return null;
        String s = String.valueOf(raw).trim();
        if (s.isEmpty()) return null;
        try {
            return Long.valueOf(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /**
     * 构建用户信息返回
     */
    private Map<String, Object> buildUserInfo(User user) {
        Map<String, Object> userInfo = new LinkedHashMap<>();
        userInfo.put("id", user.getId());
        userInfo.put("nickname", user.getNickname() != null ? user.getNickname() : "用户");
        userInfo.put("avatar", user.getAvatar() != null ? user.getAvatar() : "");
        userInfo.put("phone", user.getPhone() != null ? user.getPhone() : "");
        userInfo.put("memberLevel", user.getMemberLevel());
        userInfo.put("points", user.getPoints());
        userInfo.put("role", user.getRole());
        userInfo.put("loginTime", System.currentTimeMillis());
        return userInfo;
    }
}
