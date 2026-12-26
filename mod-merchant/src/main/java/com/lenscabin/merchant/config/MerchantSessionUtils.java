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

    /**
     * 当前登录者是否应看到「全部门店」范围的数据。
     *
     * <p>2026-12-26（LC-INV-MENU-1226）：商家管理员（FACTORY_ADMIN）登录时，
     * {@code MerchantAuthController} 里 {@code storeId} 的初值是 {@code factoryId}（默认 1），
     * 只有门店员工分支才会被覆盖成真实门店 ID。于是商家账号的 {@code currentStoreId()}
     * 返回的是 factoryId，被进销存页面当成「某一家门店」取数，顶部却显示「全部门店」——
     * 口径与显示不符，会误导商家。</p>
     *
     * <p>这里单独提供一个「范围」判定，<b>不改动 storeId 本身</b>：许多写路径（新建入库单、
     * 新建出库单）依赖 session.storeId 落库，若把它置空会写出 store_id 为空的数据。</p>
     */
    public static boolean viewAllStores() {
        String role = currentRole();
        // 商家管理员：总部视角，看全部门店
        if ("FACTORY_ADMIN".equals(role)) return true;
        // 没有门店归属的账号（未绑定门店的管理员）同样按全量看待
        return currentStoreId() == null;
    }

    /**
     * 按「门店范围」取门店 ID：商家视角返回 null（= 不限门店），门店视角返回本店 ID。
     */
    public static Long scopeStoreId() {
        return viewAllStores() ? null : currentStoreId();
    }
}
