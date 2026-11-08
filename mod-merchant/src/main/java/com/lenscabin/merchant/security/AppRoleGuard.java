package com.lenscabin.merchant.security;

import java.util.Set;

/**
 * 店员端 App 角色判定（2026-11-09 新增）。
 *
 * <p>角色取值与 {@code MerchantAppReadController#isStoreManager()} 保持一致——
 * 那里原本就有一套判断，如果两处口径不同，会出现「读得到但写不了」或反之的怪现象。
 * 这里把口径抽出来，读接口那处后续可改为调用本类（本轮不动，避免扩大改动面）。
 *
 * <p>取值的实际来源是 {@code lc_store_staff.role}，token 校验时每次回查 DB，
 * 所以员工被改权限后立即生效，不需要重新登录。
 */
public final class AppRoleGuard {

    /** 管理档：可打款、审核退款、改价改工费 */
    private static final Set<String> MANAGER_ROLES =
            Set.of("MANAGER", "STORE_ADMIN", "FACTORY_ADMIN", "OWNER");

    /** 操作档：管理档 + 店员。导购（GUIDE）不在内 */
    private static final Set<String> OPERATOR_ROLES =
            Set.of("MANAGER", "STORE_ADMIN", "FACTORY_ADMIN", "OWNER", "STAFF");

    private AppRoleGuard() {
    }

    /** 是否允许该角色执行指定档位的操作。role 为 null（未登录）一律拒绝 */
    public static boolean allows(RequireAppRole.Level level, String role) {
        if (level == null || level == RequireAppRole.Level.ANY) return true;
        if (role == null) return false;
        String r = role.trim().toUpperCase();
        if (level == RequireAppRole.Level.MANAGER) return MANAGER_ROLES.contains(r);
        if (level == RequireAppRole.Level.OPERATOR) return OPERATOR_ROLES.contains(r);
        return false;
    }

    /** 拒绝文案：要能让人看懂「该找谁」，而不是干巴巴一句无权限 */
    public static String denyMessage(RequireAppRole.Level level) {
        if (level == RequireAppRole.Level.OPERATOR) {
            return "该操作需要店长或店员权限，当前账号无权执行";
        }
        return "该操作仅店长可执行，请联系店长处理";
    }
}
