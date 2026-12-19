package com.lenscabin.saas.ai.route;

import java.util.Map;

/**
 * P1 · 试戴治理阈值（D17 初值）的单一权威来源。
 *
 * <p>纯规则、无 Spring 注解、无数据库访问、不发网络；生产校准前不得调参。
 * {@link Values#defaults()} 被 {@link TryonRouteGovernor} 无参构造直接消费；
 * {@link #parse(Map)} 为未来协调层 / 配置装配预留：缺失、非法或越界值一律安全回落默认，
 * 不抛出、不阻断启动，保证旧行为（默认初值）稳定。</p>
 */
public final class TryonGovernorDefaults {

    /** D17 初值：连续可降级失败达此数转 DEGRADED_STANDBY。 */
    public static final int FAILDOWN_THRESHOLD = 2;
    /** D17 初值：降级后最小停留秒数，窗口内不横跳。 */
    public static final long MIN_STANDBY_SECONDS = 180L;
    /** D17 初值：401/403 默认不自动降级。 */
    public static final boolean AUTH_FAIL_DEGRADE = false;
    /** D4：自动 failback 默认关闭，手动回主为主。 */
    public static final boolean AUTO_FAILBACK_ENABLED = false;
    /** D17 初值：自动回切所需连续真实主成功数（仅开关打开时被读取）。 */
    public static final int PROBE_SUCCESS_STREAK = 3;

    /** 未来装配使用的配置键名（仅约定，本期不读写数据库）。 */
    public static final String KEY_FAILDOWN_THRESHOLD = "governor.faildown.threshold";
    public static final String KEY_MIN_STANDBY_SECONDS = "governor.minStandby.seconds";
    public static final String KEY_AUTH_FAIL_DEGRADE = "governor.authFailDegrade";
    public static final String KEY_AUTO_FAILBACK_ENABLED = "governor.autoFailback.enabled";
    public static final String KEY_PROBE_SUCCESS_STREAK = "governor.probeSuccessStreak";

    private TryonGovernorDefaults() {
    }

    /** 不可变治理参数快照。 */
    public record Values(int faildownThreshold, long minStandbySeconds, boolean authFailDegrade,
                         boolean autoFailbackEnabled, int probeSuccessStreak) {
        public static Values defaults() {
            return new Values(FAILDOWN_THRESHOLD, MIN_STANDBY_SECONDS,
                    AUTH_FAIL_DEGRADE, AUTO_FAILBACK_ENABLED, PROBE_SUCCESS_STREAK);
        }
    }

    /**
     * 从键值映射安全解析治理参数；null / 空 / 非法 / 越界均回落默认。
     * 解析失败不抛异常，便于配置缺项时保持稳定默认行为。
     */
    public static Values parse(Map<String, String> props) {
        if (props == null || props.isEmpty()) {
            return Values.defaults();
        }
        int threshold = intOr(props.get(KEY_FAILDOWN_THRESHOLD), FAILDOWN_THRESHOLD, 1, 100);
        long minSeconds = longOr(props.get(KEY_MIN_STANDBY_SECONDS), MIN_STANDBY_SECONDS, 0L, 86400L);
        boolean authDegrade = boolOr(props.get(KEY_AUTH_FAIL_DEGRADE), AUTH_FAIL_DEGRADE);
        boolean autoFailback = boolOr(props.get(KEY_AUTO_FAILBACK_ENABLED), AUTO_FAILBACK_ENABLED);
        int streak = intOr(props.get(KEY_PROBE_SUCCESS_STREAK), PROBE_SUCCESS_STREAK, 1, 100);
        return new Values(threshold, minSeconds, authDegrade, autoFailback, streak);
    }

    private static int intOr(String raw, int fallback, int min, int max) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            int v = Integer.parseInt(raw.trim());
            return (v >= min && v <= max) ? v : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static long longOr(String raw, long fallback, long min, long max) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        try {
            long v = Long.parseLong(raw.trim());
            return (v >= min && v <= max) ? v : fallback;
        } catch (NumberFormatException e) {
            return fallback;
        }
    }

    private static boolean boolOr(String raw, boolean fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String v = raw.trim().toLowerCase();
        if ("true".equals(v) || "1".equals(v) || "on".equals(v) || "yes".equals(v)) {
            return true;
        }
        if ("false".equals(v) || "0".equals(v) || "off".equals(v) || "no".equals(v)) {
            return false;
        }
        return fallback;
    }
}
