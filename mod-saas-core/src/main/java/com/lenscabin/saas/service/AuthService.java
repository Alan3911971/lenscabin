package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SiteUser;
import com.lenscabin.common.repository.SiteUserRepository;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import java.time.LocalDateTime;
import java.util.Optional;

@Service
public class AuthService {

    private final SiteUserRepository userRepository;
    private final PasswordEncoder passwordEncoder;

    public AuthService(SiteUserRepository userRepository) {
        this.userRepository = userRepository;
        this.passwordEncoder = new BCryptPasswordEncoder();
    }

    public PasswordEncoder getPasswordEncoder() {
        return passwordEncoder;
    }

    /**
     * 注册新用户
     */
    public Result register(Long siteId, String username, String password, String email, String phone) {
        if (username == null || username.trim().isEmpty()) {
            return Result.fail("用户名不能为空");
        }
        if (password == null || password.length() < 6) {
            return Result.fail("密码至少6位");
        }

        Optional<SiteUser> existing = userRepository.findBySiteIdAndUsername(siteId, username);
        if (existing.isPresent()) {
            return Result.fail("用户名已存在");
        }

        SiteUser user = new SiteUser();
        user.setSiteId(siteId);
        user.setUsername(username.trim());
        user.setPassword(passwordEncoder.encode(password));
        user.setEmail(email);
        user.setPhone(phone);
        user.setRole("USER");
        user.setStatus("ACTIVE");
        user.setCreatedAt(LocalDateTime.now());
        userRepository.save(user);

        return Result.ok("注册成功", new UserSession(user));
    }

    /**
     * 用户登录
     */
    public Result login(Long siteId, String username, String password) {
        Optional<SiteUser> userOpt = userRepository.findBySiteIdAndUsername(siteId, username);

        if (userOpt.isEmpty()) {
            return Result.fail("用户名或密码错误");
        }

        SiteUser user = userOpt.get();
        if (!"ACTIVE".equals(user.getStatus())) {
            return Result.fail("账号已被禁用");
        }

        if (!passwordEncoder.matches(password, user.getPassword())) {
            return Result.fail("用户名或密码错误");
        }

        return Result.ok("登录成功", new UserSession(user));
    }



    public SiteUser updateProfile(Long userId, String email, String phone, String avatar) {
        SiteUser user = userRepository.findById(userId).orElse(null);
        if (user == null) return null;
        if (email != null) user.setEmail(email);
        if (phone != null) user.setPhone(phone);
        if (avatar != null) user.setAvatar(avatar);
        user.setUpdatedAt(java.time.LocalDateTime.now());
        return userRepository.save(user);
    }

    public boolean updatePassword(Long userId, String oldPassword, String newPassword) {
        SiteUser user = userRepository.findById(userId).orElse(null);
        if (user == null) return false;
        if (!passwordEncoder.matches(oldPassword, user.getPassword())) return false;
        user.setPassword(passwordEncoder.encode(newPassword));
        user.setUpdatedAt(java.time.LocalDateTime.now());
        userRepository.save(user);
        return true;
    }
    public static class Result {
        private boolean success;
        private String message;
        private UserSession user;

        public static Result ok(String msg, UserSession user) {
            Result r = new Result();
            r.success = true;
            r.message = msg;
            r.user = user;
            return r;
        }

        public static Result fail(String msg) {
            Result r = new Result();
            r.success = false;
            r.message = msg;
            return r;
        }

        public boolean isSuccess() { return success; }
        public String getMessage() { return message; }
        public UserSession getUser() { return user; }
    }
}
