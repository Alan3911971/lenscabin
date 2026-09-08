package com.lenscabin.merchant.config;

/**
 * 商家后台 Session 工具类
 * 替代每个 Controller 中重复的 currentFactoryId() 方法
 * <p>2026-08-03 扩展：currentUserId/currentUsername/audit() 用于审计日志</p>
 */
public class MerchantSessionUtils {

    private MerchantSessionUtils() {}

    public static Long currentFactoryId() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object fid = session.getAttribute("factoryId");
                if (fid != null) return (Long) fid;
            }
        }
        return null;
    }

    public static Long currentSiteId() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object sid = session.getAttribute("siteId");
                if (sid != null) return (Long) sid;
                // fallback: 取 storeId 再转 siteId 的逻辑放在 Controller 层
            }
        }
        return null;
    }

    public static Long currentUserId() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object uid = session.getAttribute("merchantUserId");
                if (uid instanceof Long) return (Long) uid;
            }
        }
        return null;
    }

    public static String currentUsername() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object u = session.getAttribute("merchantUser");
                return u == null ? null : u.toString();
            }
        }
        return null;
    }

    public static Long currentStoreId() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object sid = session.getAttribute("storeId");
                if (sid instanceof Long) return (Long) sid;
            }
        }
        return null;
    }

    public static String currentRole() {
        var attrs = (org.springframework.web.context.request.ServletRequestAttributes)
                org.springframework.web.context.request.RequestContextHolder.getRequestAttributes();
        if (attrs != null) {
            var session = attrs.getRequest().getSession(false);
            if (session != null) {
                Object r = session.getAttribute("merchantRole");
                return r == null ? null : r.toString();
            }
        }
        return null;
    }
}
