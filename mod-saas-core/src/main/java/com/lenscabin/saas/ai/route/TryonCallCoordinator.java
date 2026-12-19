package com.lenscabin.saas.ai.route;

import com.lenscabin.saas.service.TryonErrorClassifier.Kind;

/**
 * P1 · 试戴调用决策器（纯规则、无 Spring / 无 DB / 无网络；默认 fallback 关闭、不改变线上行为）。
 *
 * <p>只输出“本次请求应执行哪个块 + 处置原因”，不直接发起调用、不写库、不发探测；
 * 当前不被生产调用路径接线（接线留协调层后续），与 {@link TryonRouteGovernor} 同为计划内地基。</p>
 *
 * <p>保守决策顺序（硬口径②④⑦ + D3/D4/D5/D16）：</p>
 * <ol>
 *   <li>欠费 {@link Kind#QUOTA_EXHAUSTED} 最高优先：禁止跨块、禁止替付，引导充值；</li>
 *   <li>主块未配置 / 无 verified 可用候选：显式空态，禁止模拟成功、禁止擅自换供应商；</li>
 *   <li>fallback 关闭或无 Governor：恒走主块（保守默认等价现状行为）；</li>
 *   <li>fallback 开启且 Governor 允许走备：仅当与主块<b>同钱包域</b>才走备；跨钱包一律不替付、回退主块。</li>
 * </ol>
 */
public final class TryonCallCoordinator {

    /** 决策结果类别；只描述去向与处置，不携带副作用。 */
    public enum DecisionKind {
        /** 执行主块（fallback 关闭 / 未达条件 / 无 Governor 时的保守结果）。 */
        EXECUTE_PRIMARY,
        /** fallback 开启、Governor 允许且同钱包域时执行备块。 */
        EXECUTE_STANDBY,
        /** 欠费 / 余额不足：不跨块、不替付，引导充值（D5/D16）。 */
        DENY_QUOTA_EXHAUSTED,
        /** 主块未配置或无可用候选：显式空态，禁止模拟成功或危险回落。 */
        EMPTY_PRIMARY,
        /** 备块与主块不同钱包域：禁止跨钱包替付，保守回退主块决策。 */
        STANDBY_BLOCKED_WALLET
    }

    /** 不可变决策结果。 */
    public record Decision(DecisionKind kind, ProviderBlock block, String reason) {
    }

    private final boolean fallbackEnabled;
    private final TryonRouteGovernor governor;

    /** 保守默认：fallback 关闭、不持有状态机；任何请求只走主块，等价现状行为。 */
    public static TryonCallCoordinator conservativeDefault() {
        return new TryonCallCoordinator(false, null);
    }

    /**
     * @param fallbackEnabled 是否允许 Governor 驱动跨请求走备（D3；默认 false，关闭即行为不变）
     * @param governor       内存治理状态机；可为 null（null 时保守走主）
     */
    public TryonCallCoordinator(boolean fallbackEnabled, TryonRouteGovernor governor) {
        this.fallbackEnabled = fallbackEnabled;
        this.governor = governor;
    }

    /**
     * 决策一次试戴调用归属。
     *
     * @param primary       主块；null 视为未配置
     * @param standby       备块；可为 null（无备）
     * @param failureKind   本次上游失败类别；无失败传 null
     * @param primaryUsable 主块是否存在 verified 且 enabled 的可用候选
     */
    public Decision decide(ProviderBlock primary, ProviderBlock standby,
                           Kind failureKind, boolean primaryUsable) {
        if (failureKind == Kind.QUOTA_EXHAUSTED) {
            return new Decision(DecisionKind.DENY_QUOTA_EXHAUSTED, primary,
                    "欠费/余额不足：不跨块、不替付，引导充值");
        }
        if (primary == null || !primaryUsable) {
            return new Decision(DecisionKind.EMPTY_PRIMARY, primary,
                    "主块未配置或无 verified 可用候选，显式空态");
        }
        if (!fallbackEnabled || governor == null) {
            String reason = fallbackEnabled ? "Governor 缺失，保守走主" : "fallback 关闭，走主块";
            return new Decision(DecisionKind.EXECUTE_PRIMARY, primary, reason);
        }
        if (governor.shouldUseStandby()) {
            if (standby != null && ProviderBlock.sharesWallet(primary, standby)) {
                return new Decision(DecisionKind.EXECUTE_STANDBY, standby,
                        "达降级条件且同钱包域，后续请求走备");
            }
            return new Decision(DecisionKind.STANDBY_BLOCKED_WALLET, primary,
                    "备块与主块不同钱包域，禁止跨钱包替付，保守走主");
        }
        return new Decision(DecisionKind.EXECUTE_PRIMARY, primary, "未达降级条件，走主块");
    }

    public boolean isFallbackEnabled() {
        return fallbackEnabled;
    }
}
