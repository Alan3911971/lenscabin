package com.lenscabin.saas.service;

import com.lenscabin.saas.ai.route.TryonRouteGovernor;
import com.lenscabin.saas.service.TryonErrorClassifier.Kind;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * P1.2-S-b/S-c：试戴主备治理协调层（Governor 的生产接线面）。
 *
 * <p><b>职责边界</b>：只做「选哪块执行 + 结果回写 + 手动回主 + 只读状态」，不发 HTTP、不记账、不组装提示词
 * （S3 §0.1）。执行器仍由 {@link HuoshanTryonService} 持有，本类只给出 {@link Decision}。</p>
 *
 * <p><b>默认零行为变化</b>：{@value #K_ENABLED} 缺省 {@code false} 时 {@link #decide(boolean)} 恒返回
 * PRIMARY，且 {@link #onPrimaryResult(boolean, String)} 不写任何状态 —— 与改造前的「智云/火山启动期二选一」
 * 完全等价。只有显式打开开关、且备块同时满足启用条件时，才可能出现 STANDBY 选路。</p>
 *
 * <p><b>口径</b>（用户拍板）：D3 {@code onceFallback=false} —— 未达阈当次请求不切备，达阈只影响后续请求；
 * D4 手动回主为主，自动回切框架就位但默认关闭且需「冷却 + streak」双门；D5 欠费永不跨块、不替付；
 * D14 纯进程内存态，重启清零，不建表、不引缓存（S3 §2.2/§2.6）。</p>
 */
@Service
public class TryonRouteService {

    private static final Logger log = LoggerFactory.getLogger(TryonRouteService.class);

    /** 治理总开关；false 时恒 PRIMARY（灰度 G0）。 */
    public static final String K_ENABLED = "tryon.standby.enabled";
    /** 备块 id（仅展示/留痕，当前实现备块固定为火山 ARK）。 */
    public static final String K_BLOCK = "tryon.standby.block";
    /** 可用性故障人工锁主；对欠费（QUOTA_EXHAUSTED）不生效（S3 §5.2）。 */
    public static final String K_FORCE_PRIMARY = "tryon.standby.forcePrimary";
    /** 连续可降级失败达此数转备（D17 初值 2）。 */
    public static final String K_FAILDOWN_THRESHOLD = "tryon.standby.faildownThreshold";
    /** 回切冷却秒数（D17 初值 180）：只约束「回主」，不约束「切备」。 */
    public static final String K_MIN_STANDBY_SECONDS = "tryon.standby.minStandbySeconds";
    /** 401/403 是否计入降级（D17 初值 false）。 */
    public static final String K_AUTH_FAIL_DEGRADE = "tryon.standby.authFailDegrade";
    /** 自动回切所需连续真实主成功数（D17 初值 3）。 */
    public static final String K_PROBE_SUCCESS_STREAK = "tryon.standby.probeSuccessStreak";
    /** 自动回切开关（D4 默认 false：手动回主为主）。 */
    public static final String K_AUTO_FAILBACK_ENABLED = "tryon.standby.autoFailbackEnabled";
    /** 备块（火山 ARK）启用门禁；未取得真实 model/key 实测前必须保持 false（D13 同源口径）。 */
    public static final String K_STANDBY_ARK_ENABLED = "volc.tryon.ark.enabled";

    private static final String DEFAULT_BLOCK = "volc.tryon.ark";
    private static final Pattern STATUS_IN_TEXT = Pattern.compile("(?:HTTP|API)\\s*(\\d{3})");

    private final SaasConfigService config;

    /** 参数签名变化才重建，避免每次请求 new；重建会清零计数，故仅在阈值/开关真变时发生。 */
    private volatile TryonRouteGovernor governor;
    private volatile String governorSignature = "";

    public TryonRouteService(SaasConfigService config) {
        this.config = config;
    }

    /** 选路角色。 */
    public enum Role {
        PRIMARY,
        STANDBY
    }

    /**
     * 一次请求的选路结论。
     *
     * @param role              PRIMARY=走智云主块；STANDBY=走火山备块
     * @param reason            决策原因（PRIMARY_HEALTHY / DEGRADED_STANDBY / PURE_PRIMARY_DISABLED /
     *                          FORCE_PRIMARY_LOCKED / NO_STANDBY_BLOCK / PRIMARY_BLOCK_UNAVAILABLE）
     * @param governanceEnabled 治理开关是否打开
     * @param standbyAvailable  备块当前是否可用（开关 + key）
     */
    public record Decision(Role role, String reason, boolean governanceEnabled, boolean standbyAvailable) {
    }

    /** 只读状态快照（面板/内部接口用；全部为进程内存态，非全局一致结论）。 */
    public record Status(String state, int failCount, int successStreak, long degradedSinceMs,
                         int faildownThreshold, long minStandbySeconds, boolean authFailDegrade,
                         boolean autoFailbackEnabled, int probeSuccessStreak,
                         boolean governanceEnabled, boolean forcePrimary,
                         boolean standbyAvailable, String standbyBlock) {
    }

    /**
     * 选路决策。
     *
     * @param standbyAvailable 调用方判定的备块可用性（{@value #K_STANDBY_ARK_ENABLED} 且 ARK key 非空）
     */
    public Decision decide(boolean standbyAvailable) {
        Settings s = settings();
        if (!s.enabled()) {
            return new Decision(Role.PRIMARY, "PURE_PRIMARY_DISABLED", false, standbyAvailable);
        }
        if (s.forcePrimary()) {
            // 仅锁可用性故障；欠费由错误矩阵独立处理，forcePrimary 对 FUND 不生效
            return new Decision(Role.PRIMARY, "FORCE_PRIMARY_LOCKED", true, standbyAvailable);
        }
        if (!standbyAvailable) {
            // G1 观测：只计数不切备（S3 §6.1）
            return new Decision(Role.PRIMARY, "NO_STANDBY_BLOCK", true, false);
        }
        TryonRouteGovernor g = governor(s);
        if (g.shouldUseStandby()) {
            return new Decision(Role.STANDBY, "DEGRADED_STANDBY", true, true);
        }
        return new Decision(Role.PRIMARY, "PRIMARY_HEALTHY", true, true);
    }

    /**
     * 主块（智云）结果回写。治理关闭时不写任何状态，保证默认零行为变化。
     */
    public void onPrimaryResult(boolean success, String errorMessage) {
        Settings s = settings();
        if (!s.enabled()) {
            return;
        }
        TryonRouteGovernor g = governor(s);
        if (success) {
            g.recordPrimarySuccess();
            return;
        }
        Kind kind = classify(errorMessage);
        TryonRouteGovernor.State before = g.state();
        TryonRouteGovernor.State after = g.recordPrimaryFailure(kind);
        log.info("[AI试戴治理] 主块失败 kind={} degradable={} state {}→{} failCount={} msg={}",
                kind, TryonErrorClassifier.isDegradable(kind), before, after, g.failCount(),
                errorMessage == null ? "" : truncate(errorMessage));
    }

    /**
     * 备块结果回写：<b>不更新主失败计数与主成功 streak</b>（S3 §4 补充规则 1），只留痕。
     * 备自身欠费同样不替付、不回切欠费主。
     */
    public void onStandbyResult(boolean success, String errorMessage) {
        if (!settings().enabled()) {
            return;
        }
        if (success) {
            log.info("[AI试戴治理] 备块成功（不计入主成功 streak）");
            return;
        }
        Kind kind = classify(errorMessage);
        log.warn("[AI试戴治理] 备块失败 kind={} quotaRelated={} msg={}",
                kind, kind == Kind.QUOTA_EXHAUSTED, errorMessage == null ? "" : truncate(errorMessage));
    }

    /** D4 主要回切手段：手动回主。 */
    public void manualRecover(String operator, String reason) {
        Settings s = settings();
        if (!s.enabled()) {
            // 关闭态下状态恒 PRIMARY，回主无副作用，但仍留痕便于排查误操作
            log.info("[AI试戴治理] 治理未启用，忽略手动回主 operator={}", operator);
            return;
        }
        String who = operator == null || operator.isBlank() ? "unknown" : operator;
        governor(s).manualRecover(who + ":" + (reason == null || reason.isBlank() ? "manual" : reason));
        log.warn("[AI试戴治理] 手动回主 operator={} reason={}", who, reason);
    }

    /**
     * 只读状态；异常不外抛（面板不可因为读配置失败而 500）。
     *
     * @param standbyAvailable 备块可用性由调用方判定后回传，避免本类耦合执行器内部字段
     */
    public Status status(boolean standbyAvailable) {
        Settings s = settings();
        TryonRouteGovernor g = governor(s);
        return new Status(g.state().name(), g.failCount(), g.successStreak(), g.degradedSinceMs(),
                s.faildownThreshold(), s.minStandbySeconds(), s.authFailDegrade(),
                s.autoFailbackEnabled(), s.probeSuccessStreak(),
                s.enabled(), s.forcePrimary(), standbyAvailable, s.block());
    }

    /** 备块启用门禁（配置侧）；ARK key 是否为空由调用方补充判定。 */
    public boolean isStandbyBlockEnabled() {
        return bool(K_STANDBY_ARK_ENABLED, false);
    }

    // ------------------------------------------------------------------ 内部

    private TryonRouteGovernor governor(Settings s) {
        String sig = s.signature();
        TryonRouteGovernor local = governor;
        if (local != null && sig.equals(governorSignature)) {
            return local;
        }
        synchronized (this) {
            if (governor == null || !sig.equals(governorSignature)) {
                governor = new TryonRouteGovernor(s.faildownThreshold(), s.minStandbySeconds(),
                        s.authFailDegrade(), s.autoFailbackEnabled(), s.probeSuccessStreak(),
                        System::currentTimeMillis);
                governorSignature = sig;
                log.info("[AI试戴治理] 参数装配 threshold={} minStandby={}s authFailDegrade={} autoFailback={} streak={}",
                        s.faildownThreshold(), s.minStandbySeconds(), s.authFailDegrade(),
                        s.autoFailbackEnabled(), s.probeSuccessStreak());
            }
            return governor;
        }
    }

    private Settings settings() {
        boolean enabled = bool(K_ENABLED, false);
        boolean forcePrimary = bool(K_FORCE_PRIMARY, false);
        int threshold = integer(K_FAILDOWN_THRESHOLD, 2, 1, 100);
        long minStandby = integer(K_MIN_STANDBY_SECONDS, 180, 0, 86400);
        boolean authDegrade = bool(K_AUTH_FAIL_DEGRADE, false);
        boolean autoFailback = bool(K_AUTO_FAILBACK_ENABLED, false);
        int streak = integer(K_PROBE_SUCCESS_STREAK, 3, 1, 100);
        String block = text(K_BLOCK, DEFAULT_BLOCK);
        return new Settings(enabled, forcePrimary, threshold, minStandby, authDegrade, autoFailback, streak, block);
    }

    private String text(String key, String def) {
        try {
            String v = config.get(key, def);
            return v == null || v.isBlank() ? def : v.trim();
        } catch (Exception e) {
            return def;
        }
    }

    private boolean bool(String key, boolean def) {
        String v = text(key, null);
        if (v == null) {
            return def;
        }
        String s = v.toLowerCase();
        if ("true".equals(s) || "1".equals(s) || "on".equals(s) || "yes".equals(s)) {
            return true;
        }
        if ("false".equals(s) || "0".equals(s) || "off".equals(s) || "no".equals(s)) {
            return false;
        }
        return def;
    }

    private int integer(String key, int def, int min, int max) {
        try {
            int v = Integer.parseInt(text(key, String.valueOf(def)));
            return v < min ? min : Math.min(v, max);
        } catch (Exception e) {
            return def;
        }
    }

    /** 从上游失败文案判定错误类；优先抽 HTTP/API 状态码，再退回文案规则。 */
    public static Kind classify(String message) {
        return TryonErrorClassifier.classify(extractStatus(message), null, message);
    }

    static Integer extractStatus(String message) {
        if (message == null || message.isEmpty()) {
            return null;
        }
        Matcher m = STATUS_IN_TEXT.matcher(message);
        if (!m.find()) {
            return null;
        }
        try {
            return Integer.valueOf(m.group(1));
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private static String truncate(String s) {
        return s.length() <= 200 ? s : s.substring(0, 200) + "…";
    }

    /** 不可变参数快照；{@link #signature()} 用于判断是否需要重建 Governor。 */
    private record Settings(boolean enabled, boolean forcePrimary, int faildownThreshold,
                            long minStandbySeconds, boolean authFailDegrade, boolean autoFailbackEnabled,
                            int probeSuccessStreak, String block) {
        String signature() {
            return enabled + "|" + forcePrimary + "|" + faildownThreshold + "|" + minStandbySeconds
                    + "|" + authFailDegrade + "|" + autoFailbackEnabled + "|" + probeSuccessStreak
                    + "|" + block;
        }
    }
}
