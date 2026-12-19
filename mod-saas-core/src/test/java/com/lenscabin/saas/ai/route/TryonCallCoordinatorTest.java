package com.lenscabin.saas.ai.route;

import com.lenscabin.saas.service.TryonErrorClassifier.Kind;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 · TryonCallCoordinator 保守决策规则单测（纯 JUnit5，无 Spring / 无 DB / 无网络）。
 */
class TryonCallCoordinatorTest {

    /** 构造一个已达阈、已过最小备用窗口、允许 shouldUseStandby() 的 Governor。 */
    private TryonRouteGovernor readyGovernor(long[] clock) {
        TryonRouteGovernor g = new TryonRouteGovernor(2, 180, false, false, 3, () -> clock[0]);
        g.recordPrimaryFailure(Kind.RATE_LIMIT_429);
        g.recordPrimaryFailure(Kind.RATE_LIMIT_429);
        clock[0] = 181_000L;
        return g;
    }

    @Test
    void conservativeDefault_alwaysPrimary() {
        TryonCallCoordinator c = TryonCallCoordinator.conservativeDefault();
        assertFalse(c.isFallbackEnabled());
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON,
                Kind.TIMEOUT, true);
        assertEquals(TryonCallCoordinator.DecisionKind.EXECUTE_PRIMARY, d.kind());
        assertEquals(ProviderBlock.ZY_TRYON, d.block());
    }

    @Test
    void quotaExhausted_deniedRegardlessOfFallback() {
        long[] clock = {0};
        TryonCallCoordinator c = new TryonCallCoordinator(true, readyGovernor(clock));
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON,
                Kind.QUOTA_EXHAUSTED, true);
        assertEquals(TryonCallCoordinator.DecisionKind.DENY_QUOTA_EXHAUSTED, d.kind());
    }

    @Test
    void emptyPrimary_whenNoUsableCandidate() {
        TryonCallCoordinator c = TryonCallCoordinator.conservativeDefault();
        assertEquals(TryonCallCoordinator.DecisionKind.EMPTY_PRIMARY,
                c.decide(ProviderBlock.ZY_TRYON, null, null, false).kind());
        assertEquals(TryonCallCoordinator.DecisionKind.EMPTY_PRIMARY,
                c.decide(null, null, null, true).kind());
    }

    @Test
    void standbyAllowed_onlyWithinSameWallet() {
        long[] clock = {0};
        TryonCallCoordinator c = new TryonCallCoordinator(true, readyGovernor(clock));
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.ZY_TRYON,
                null, true);
        assertEquals(TryonCallCoordinator.DecisionKind.EXECUTE_STANDBY, d.kind());
        assertEquals(ProviderBlock.ZY_TRYON, d.block());
    }

    @Test
    void standbyBlocked_acrossWallet_noSubstitutePayment() {
        long[] clock = {0};
        TryonCallCoordinator c = new TryonCallCoordinator(true, readyGovernor(clock));
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON,
                null, true);
        assertEquals(TryonCallCoordinator.DecisionKind.STANDBY_BLOCKED_WALLET, d.kind());
        assertEquals(ProviderBlock.ZY_TRYON, d.block());
    }

    @Test
    void primaryWhenGovernorNotDegraded() {
        long[] clock = {0};
        TryonRouteGovernor g = new TryonRouteGovernor(2, 180, false, false, 3, () -> clock[0]);
        TryonCallCoordinator c = new TryonCallCoordinator(true, g);
        assertEquals(TryonCallCoordinator.DecisionKind.EXECUTE_PRIMARY,
                c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON, Kind.TIMEOUT, true).kind());
    }

    @Test
    void primaryWhenGovernorMissing() {
        TryonCallCoordinator c = new TryonCallCoordinator(true, null);
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON,
                Kind.UPSTREAM_5XX, true);
        assertEquals(TryonCallCoordinator.DecisionKind.EXECUTE_PRIMARY, d.kind());
        assertTrue(d.reason().contains("Governor 缺失"));
    }

    @Test
    void quotaExhaustedOutranksEmptyPrimary() {
        // 阻断优先级：即使主块无可用候选，欠费仍先判拒绝（D5），不进入空态回落逻辑。
        TryonCallCoordinator c = TryonCallCoordinator.conservativeDefault();
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, null,
                Kind.QUOTA_EXHAUSTED, false);
        assertEquals(TryonCallCoordinator.DecisionKind.DENY_QUOTA_EXHAUSTED, d.kind());
    }

    @Test
    void readyGovernor_withoutStandby_isBlocked_notSubstitute() {
        // 达降级条件但未配置备块：不替付、不臆造备块，保守回到主块决策位。
        long[] clock = {0};
        TryonCallCoordinator c = new TryonCallCoordinator(true, readyGovernor(clock));
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, null, null, true);
        assertEquals(TryonCallCoordinator.DecisionKind.STANDBY_BLOCKED_WALLET, d.kind());
        assertEquals(ProviderBlock.ZY_TRYON, d.block());
    }

    @Test
    void fallbackOff_reasonSaysExecutePrimary() {
        TryonCallCoordinator c = TryonCallCoordinator.conservativeDefault();
        TryonCallCoordinator.Decision d = c.decide(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON,
                Kind.TIMEOUT, true);
        assertEquals(TryonCallCoordinator.DecisionKind.EXECUTE_PRIMARY, d.kind());
        assertTrue(d.reason().contains("fallback 关闭"));
    }
}
