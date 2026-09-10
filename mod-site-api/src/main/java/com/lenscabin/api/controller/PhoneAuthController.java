package com.lenscabin.api.controller;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.web.bind.annotation.*;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 手机号验证码登录 + 账号密码登录（使用统一用户表lc_user）
 */
@RestController
@RequestMapping("/api/v1/auth")
public class PhoneAuthController {

    private final UserRepository userRepository;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public PhoneAuthController(UserRepository userRepository) {
        this.userRepository = userRepository;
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

            // 查询用户（先按username查，再按phone查）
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

            if (user == null) {
                r.put("success", false);
                r.put("message", "账号不存在，请先注册或使用验证码登录");
                return r;
            }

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
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "登录失败: " + e.getMessage());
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
