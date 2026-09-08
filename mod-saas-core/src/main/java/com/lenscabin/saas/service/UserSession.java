package com.lenscabin.saas.service;

import com.lenscabin.common.entity.SiteUser;

/**
 * 当前登录用户会话（通过 HttpSession 存储）
 */
public class UserSession {
    private Long userId;
    private String username;
    private String email;
    private String avatar;
    private String phone;
    private String role;

    public UserSession() {}

    public UserSession(SiteUser user) {
        this.userId = user.getId();
        this.username = user.getUsername();
        this.email = user.getEmail();
        this.avatar = user.getAvatar();
        this.phone = user.getPhone();
        this.role = user.getRole();
    }

    public Long getUserId() { return userId; }
    public void setUserId(Long userId) { this.userId = userId; }
    public String getUsername() { return username; }
    public void setUsername(String username) { this.username = username; }
    public String getEmail() { return email; }
    public void setEmail(String email) { this.email = email; }
    public String getAvatar() { return avatar; }
    public void setAvatar(String avatar) { this.avatar = avatar; }
    public String getPhone() { return phone; }
    public void setPhone(String phone) { this.phone = phone; }

public String getRole() { return role; }
    public void setRole(String role) { this.role = role; }
    public boolean isLoggedIn() { return userId != null; }
}
