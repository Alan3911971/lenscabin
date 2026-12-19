package com.lenscabin.common.entity;

import java.util.List;

/**
 * 当前登录用户上下文信息
 */
public class SessionUser {
    private Long userId;
    private String username;
    private String role;        // SAAS_ADMIN / FACTORY_ADMIN / STORE_MANAGER / STAFF / OPTICIAN
    private Long factoryId;
    private Long storeId;
    private String realName;
    private List<String> permissions;

    public static SessionUser of(Long userId, String username, String role, Long factoryId, Long storeId) {
        SessionUser u = new SessionUser();
        u.userId = userId;
        u.username = username;
        u.role = role;
        u.factoryId = factoryId;
        u.storeId = storeId;
        return u;
    }

    public boolean isSaasAdmin() { return "SAAS_ADMIN".equals(role); }
    public boolean isFactoryAdmin() { return "FACTORY_ADMIN".equals(role); }
    public boolean isStoreManager() { return "STORE_MANAGER".equals(role); }
    public boolean isStoreStaff() { return "STAFF".equals(role) || "STORE_MANAGER".equals(role); }
    public boolean isOptician() { return "OPTICIAN".equals(role); }

    // getters
    public Long getUserId() { return userId; }
    public String getUsername() { return username; }
    public String getRole() { return role; }
    public Long getFactoryId() { return factoryId; }
    public Long getStoreId() { return storeId; }
    public String getRealName() { return realName; }

    public void setFactoryId(Long factoryId) { this.factoryId = factoryId; }
    public void setRealName(String realName) { this.realName = realName; }

    public List<String> getPermissions() { return permissions; }
    public void setPermissions(List<String> permissions) { this.permissions = permissions; }

    /** 检查是否拥有某模块权限 */
    public boolean hasPermission(String moduleKey) {
        if (isSaasAdmin() || isFactoryAdmin() || isStoreManager()) return true;
        return permissions != null && permissions.contains(moduleKey);
    }
}