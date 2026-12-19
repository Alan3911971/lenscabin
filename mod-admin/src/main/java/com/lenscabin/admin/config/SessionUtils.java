package com.lenscabin.admin.config;

import com.lenscabin.common.entity.SessionUser;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * Session工具类
 * <p>2026-08-03 扩展：currentUserId/currentUsername 用于审计日志</p>
 */
public class SessionUtils {

    public static SessionUser currentUser() {
        ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
        if (attrs == null) return null;
        HttpSession session = attrs.getRequest().getSession(false);
        if (session == null) return null;
        return (SessionUser) session.getAttribute(AdminAuthInterceptor.SESSION_KEY);
    }

    public static SessionUser currentUser(HttpServletRequest request) {
        HttpSession session = request.getSession(false);
        if (session == null) return null;
        return (SessionUser) session.getAttribute(AdminAuthInterceptor.SESSION_KEY);
    }

    public static Long currentStoreId() {
        SessionUser u = currentUser();
        return u != null ? u.getStoreId() : null;
    }

    /**
     * 当前门店；账号未绑定门店（如 SaaS 后台的 SAAS_ADMIN）时按门店 1 预览。
     * 与数据报表、取镜、库存接口的既有口径一致，避免同一后台里各页面门店归属不同。
     */
    public static Long currentStoreIdOrDefault() {
        Long storeId = currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    public static Long currentFactoryId() {
        SessionUser u = currentUser();
        return u != null ? u.getFactoryId() : null;
    }

    public static String currentRole() {
        SessionUser u = currentUser();
        return u != null ? u.getRole() : null;
    }

    public static Long currentUserId() {
        SessionUser u = currentUser();
        return u != null ? u.getUserId() : null;
    }

    public static String currentUsername() {
        SessionUser u = currentUser();
        return u != null ? u.getUsername() : null;
    }
}