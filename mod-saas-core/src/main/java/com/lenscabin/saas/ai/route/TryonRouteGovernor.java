package com.lenscabin.saas.ai.route;

import com.lenscabin.saas.service.TryonErrorClassifier.Kind;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.List;
import java.util.function.LongSupplier;

/**
 * P1 · 试戴路由治理状态机（Governor 初版，D3 / D4 已拍板口径）。
 *
 * <p>设计约束（用户硬口径 + 决策清单）：</p>
 * <ul>
 *   <li><b>D3 onceFallback=false</b>：本类只表达“整体状态”，失败累计 / 降级迁移只作用于<b>后续请求</b>；
 *       不提供“当前请求内立即主→备”的切换 API，单请求主→备至多一次由未来协调层（coordinator）保证。</li>
 *   <li><b>D4 手动回主为主</b>：自动 failback 框架就位（连续成功 streak 可计算），但 {@code autoFailbackEnabled}
 *       默认 false；真实主成功不会被伪造、不发计费探测；回主以 {@link #manualRecover(String)} 为主。</li>
 *   <li><b>D5 / §5.2 欠费不跨块</b>：{@link Kind#QUOTA_EXHAUSTED} 绝不计入降级失败数、绝不触发切备；
 *       {@link Kind#AUTH_401} 在 {@code authFailDegrade=false}（D17 初值）时也不计入。</li>
 *   <li><b>D14 默认①</b>：纯进程内存态，不引入 Redis / 状态表；不写库、不发网络、不发探测请求。</li>
 *   <li><b>D17 初值</b>：faildownThreshold=2、minStandbySeconds=180、probeSuccessStreak=3、authFailDegrade=false、
 *       autoFailbackEnabled=false；生产校准后置，样本不足不调参。</li>
 * </ul>
 *
 * <p>本类为无 Spring 注解的纯 POJO，线程安全（方法级同步），便于离线单测；当前阶段由协调层接线，
 * 接线前不改变任何线上调用行为。</p>
 */
public final class TryonRouteGovernor {

    /** 治理状态：PRIMARY=主执行；DEGRADED_STANDBY=后续请求可走备（达阈后跨请求生效）。 */
    public enum State {
        PRIMARY,
        DEGRADED_STANDBY
    }

    /** 事件类型：仅用于观测留痕，不驱动外部副作用。 */
    public enum EventType {
        FAIL_COUNTED,
        QUOTA_BLOCKED,
        AUTH_IGNORED,
        OTHER_IGNORED,
        DEGRADED,
        PRIMARY_SUCCESS,
        MANUAL_RECOVER
    }

    /** 不可变事件快照（seq 单调递增）。 */
    public record GovernorEvent(long seq, long timeMs, EventType type, Kind kind,
                                State stateAfter, int failCount, String detail) {
    }

    private static final int MAX_EVENTS = 50;

    private final int faildownThreshold;
    private final long minStandbyMs;
    private final boolean authFailDegrade;
    private final boolean autoFailbackEnabled;
    private final int probeSuccessStreak;
    private final LongSupplier nowMs;

    private State state = State.PRIMARY;
    private int failCount;
    private int successStreak;
    private long degradedSinceMs;
    private final Deque<GovernorEvent> events = new ArrayDeque<>();
    private long seq;

    /** D17 开发期默认初值；生产校准前不得调参；默认值集中于 {@link TryonGovernorDefaults}。 */
    public TryonRouteGovernor() {
        this(TryonGovernorDefaults.Values.defaults().faildownThreshold(),
                TryonGovernorDefaults.Values.defaults().minStandbySeconds(),
                TryonGovernorDefaults.Values.defaults().authFailDegrade(),
                TryonGovernorDefaults.Values.defaults().autoFailbackEnabled(),
                TryonGovernorDefaults.Values.defaults().probeSuccessStreak(),
                System::currentTimeMillis);
    }

    /**
     * @param faildownThreshold     连续可降级失败达此数才转 DEGRADED_STANDBY（D17=2）
     * @param minStandbySeconds    降级后最小停留秒数，窗口内不允许回切 / 反复横跳（D17=180）
     * @param authFailDegrade      401/403 是否计入降级（D17 初值 false：密钥问题只提示、不自动降级）
     * @param autoFailbackEnabled  是否允许框架建议自动回切（D4 默认 false：手动回主为主）
     * @param probeSuccessStreak   自动回切所需连续真实主成功数（D17=3；仅在开关打开时被读取）
     * @param nowMs                当前毫秒时间源（测试可注入固定 / 递增序列）
     */
    public TryonRouteGovernor(int faildownThreshold, long minStandbySeconds, boolean authFailDegrade,
                               boolean autoFailbackEnabled, int probeSuccessStreak, LongSupplier nowMs) {
        this.faildownThreshold = Math.max(1, faildownThreshold);
        this.minStandbyMs = Math.max(0L, minStandbySeconds * 1000L);
        this.authFailDegrade = authFailDegrade;
        this.autoFailbackEnabled = autoFailbackEnabled;
        this.probeSuccessStreak = Math.max(1, probeSuccessStreak);
        this.nowMs = nowMs != null ? nowMs : System::currentTimeMillis;
    }

    /**
     * 记录一次主供应商失败并按错误类别决定是否累计降级计数。
     *
     * @return 迁移后的状态（迁移只影响后续请求，不构成当前请求切换）
     */
    public synchronized State recordPrimaryFailure(Kind kind) {
        Kind k = kind == null ? Kind.OTHER : kind;
        switch (k) {
            case QUOTA_EXHAUSTED -> {
                // D5：欠费 / 余额不足禁止跨块、禁止替付；不累计、不降级。
                append(EventType.QUOTA_BLOCKED, k, "欠费不跨块，不累计降级");
                return state;
            }
            case AUTH_401 -> {
                if (!authFailDegrade) {
                    append(EventType.AUTH_IGNORED, k, "authFailDegrade=false，401/403 不计入降级");
                    return state;
                }
                countDegradableFailure(k);
            }
            case OTHER -> {
                append(EventType.OTHER_IGNORED, k, "未归类错误保守不降级");
                return state;
            }
            case TIMEOUT, UPSTREAM_5XX, RATE_LIMIT_429, NOT_FOUND_404 -> countDegradableFailure(k);
        }
        return state;
    }

    private void countDegradableFailure(Kind k) {
        failCount++;
        successStreak = 0;
        append(EventType.FAIL_COUNTED, k, "failCount=" + failCount);
        if (state == State.PRIMARY && failCount >= faildownThreshold) {
            state = State.DEGRADED_STANDBY;
            degradedSinceMs = nowMs.getAsLong();
            append(EventType.DEGRADED, k, "达阈值转 DEGRADED_STANDBY（后续请求生效）");
        }
    }

    /**
     * 记录一次真实主成功（仅由真实上游成功调用触发，禁止探测伪造）。
     * 清零失败计数并累计成功 streak；<b>不自动回切</b>（D4），回主以手动为主。
     */
    public synchronized void recordPrimarySuccess() {
        failCount = 0;
        successStreak++;
        append(EventType.PRIMARY_SUCCESS, null, "successStreak=" + successStreak);
    }

    /**
     * 后续请求是否应走备块。<b>达阈即走备</b>：时间为
     * {@code minStandbySeconds} 的冷却门只约束「回切」（{@link #shouldAutoRecover()}），
     * 不约束「切备」——把回切门误用到切备上，会让主已连续失败后还要再白打三分钟（S3 §2.4 / §2.5）。
     * PRIMARY 状态恒为 false（D3：不在当前请求内横跳）。
     */
    public synchronized boolean shouldUseStandby() {
        return state == State.DEGRADED_STANDBY;
    }

    /**
     * 自动回切“建议”（框架就位但默认不执行）：开关打开 + 已降级 + <b>冷却已过</b> + 连续真实成功达 streak
     * 四条同时满足才返回 true（S3 §2.5 双门）；本方法不改变状态，实际回切由协调层决定；
     * D4 下默认开关关闭，因此回主通常应走 {@link #manualRecover(String)}。
     */
    public synchronized boolean shouldAutoRecover() {
        if (!autoFailbackEnabled || state != State.DEGRADED_STANDBY) {
            return false;
        }
        if (nowMs.getAsLong() - degradedSinceMs < minStandbyMs) {
            return false;
        }
        return successStreak >= probeSuccessStreak;
    }

    /** 进入 DEGRADED 的时间戳（毫秒）；未降级为 0。仅供只读面板与回切判定展示。 */
    public synchronized long degradedSinceMs() {
        return degradedSinceMs;
    }

    /** D4 主要回切手段：手动回主，清零计数与 streak。 */
    public synchronized void manualRecover(String reason) {
        state = State.PRIMARY;
        failCount = 0;
        successStreak = 0;
        degradedSinceMs = 0L;
        append(EventType.MANUAL_RECOVER, null, reason == null ? "manual" : reason);
    }

    public synchronized State state() {
        return state;
    }

    public synchronized int failCount() {
        return failCount;
    }

    public synchronized int successStreak() {
        return successStreak;
    }

    /** 事件快照副本（最近最多 {@link #MAX_EVENTS} 条，按时间升序）。 */
    public synchronized List<GovernorEvent> snapshotEvents() {
        return new ArrayList<>(events);
    }

    private void append(EventType type, Kind kind, String detail) {
        GovernorEvent event = new GovernorEvent(
                ++seq, nowMs.getAsLong(), type, kind, state, failCount, detail);
        events.addLast(event);
        while (events.size() > MAX_EVENTS) {
            events.pollFirst();
        }
    }
}
