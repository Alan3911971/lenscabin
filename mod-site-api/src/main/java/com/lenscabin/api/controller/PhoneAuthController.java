package com.lenscabin.api.controller;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.api.service.SiteTokenService;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 手机号验证码登录 + 账号密码登录（使用统一用户表lc_user + 门店员工表lc_store_staff）
 */
@RestController
@RequestMapping("/api/v1/auth")
public class PhoneAuthController {

    private final UserRepository userRepository;
    private final StoreStaffRepository storeStaffRepository;
    private final SiteTokenService siteTokenService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public PhoneAuthController(UserRepository userRepository, StoreStaffRepository storeStaffRepository,
                               SiteTokenService siteTokenService) {
        this.userRepository = userRepository;
        this.storeStaffRepository = storeStaffRepository;
        this.siteTokenService = siteTokenService;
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

    // 内存存储验证码（手机号 -> 验证码+过期时间）
    private static final Map<String, Map<String, Object>> smsCodeStore = new ConcurrentHashMap<>();
    private static final long SMS_CODE_EXPIRE_MS = 5 * 60 * 1000; // 5分钟过期
    private static final String TEST_SMS_CODE = "123456"; // 测试用固定验证码

    /**
     * 发送短信验证码
     * 实际项目中需要调用短信服务（阿里云/腾讯云等），这里先用固定测试码
     */
    @PostMapping("/sms/send")
    public Map<String, Object> sendSmsCode(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            String phone = body.get("phone") != null ? body.get("phone").toString() : "";
            if (phone.isEmpty() || !phone.matches("^1[3-9]\\d{9}$")) {
                r.put("success", false);
                r.put("message", "请输入正确的手机号");
                return r;
            }

            String code = TEST_SMS_CODE; // 测试用固定验证码

            // 存储验证码
            Map<String, Object> codeData = new HashMap<>();
            codeData.put("code", code);
            codeData.put("expireTime", System.currentTimeMillis() + SMS_CODE_EXPIRE_MS);
            smsCodeStore.put(phone, codeData);

            r.put("success", true);
            r.put("message", "验证码已发送（测试码：" + code + "）");
            r.put("expireSeconds", 300);
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "发送失败: " + e.getMessage());
        }
        return r;
    }

    /**
     * 验证码登录
     */
    @PostMapping("/sms/login")
    public Map<String, Object> smsLogin(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            String phone = body.get("phone") != null ? body.get("phone").toString() : "";
            String code = body.get("code") != null ? body.get("code").toString() : "";

            if (phone.isEmpty()) {
                r.put("success", false);
                r.put("message", "请输入手机号");
                return r;
            }
            if (code.isEmpty()) {
                r.put("success", false);
                r.put("message", "请输入验证码");
                return r;
            }

            // 验证验证码
            Map<String, Object> codeData = smsCodeStore.get(phone);
            if (codeData == null) {
                r.put("success", false);
                r.put("message", "请先获取验证码");
                return r;
            }
            long expireTime = (Long) codeData.get("expireTime");
            if (System.currentTimeMillis() > expireTime) {
                r.put("success", false);
                r.put("message", "验证码已过期，请重新获取");
                return r;
            }
            String savedCode = (String) codeData.get("code");
            if (!savedCode.equals(code)) {
                r.put("success", false);
                r.put("message", "验证码错误");
                return r;
            }

            // 验证码正确，删除已使用的验证码
            smsCodeStore.remove(phone);

            // 查询或创建用户
            User user = findOrCreateUserByPhone(phone);

            // 构建用户信息
            Map<String, Object> userInfo = buildUserInfo(user);
            String userToken = UUID.randomUUID().toString().replace("-", "");

            r.put("success", true);
            r.put("userToken", userToken);
            r.put("userInfo", userInfo);
            r.put("message", "登录成功");
            putSiteToken(r, user);
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "登录失败: " + e.getMessage());
        }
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

            // 验证验证码
            Map<String, Object> codeData = smsCodeStore.get(phone);
            if (codeData == null) {
                r.put("success", false);
                r.put("message", "请先获取验证码");
                return r;
            }
            long expireTime = (Long) codeData.get("expireTime");
            if (System.currentTimeMillis() > expireTime) {
                r.put("success", false);
                r.put("message", "验证码已过期，请重新获取");
                return r;
            }
            String savedCode = (String) codeData.get("code");
            if (!savedCode.equals(code)) {
                r.put("success", false);
                r.put("message", "验证码错误");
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

            // 删除已使用的验证码
            smsCodeStore.remove(phone);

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
     * 根据手机号查询或创建用户
     */
    private User findOrCreateUserByPhone(String phone) {
        Optional<User> existing = userRepository.findByPhone(phone);
        if (existing.isPresent()) {
            return existing.get();
        }
        // 创建新用户（C端顾客角色）
        User user = new User();
        user.setPhone(phone);
        user.setNickname("用户" + phone.substring(phone.length() - 4));
        user.setRole("CUSTOMER");
        user.setStatus("ACTIVE");
        user.setMemberLevel("NORMAL");
        user.setPoints(0);
        user.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy"); // 默认密码占位
        user.setCreatedAt(java.time.LocalDateTime.now());
        user.setUpdatedAt(java.time.LocalDateTime.now());
        return userRepository.save(user);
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
