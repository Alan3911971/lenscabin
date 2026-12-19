package com.lenscabin.saas.ai.route;

import com.lenscabin.saas.service.TryonErrorClassifier.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 · TryonRouteGovernor 状态迁移纯单元测试（D3/D4/§5.2/D17 初值）。
 * 不装配 Spring、不发网络、不触数据库；时间源可注入，便于验证最小备用窗口。
 */
class TryonRouteGovernorTest {

    private long[] clock;

    private TryonRouteGovernor governor;

    @BeforeEach
    void setUp() {
        clock = new long[]{0L};
        // threshold=2, minStandby=180s, authFailDegrade=false, autoFailback=false, streak=3
        governor = new TryonRouteGovernor(2, 180, false, false, 3, () -> clock[0]);
    }

    private void advance(long ms) {
        clock[0] += ms;
    }

    @Test
    void defaults_startInPrimaryAndNeverRouteToStandby() {
        assertEquals(TryonRouteGovernor.State.PRIMARY, governor.state());
        assertFalse(governor.shouldUseStandby(), "PRIMARY 状态不允许走备（D3 不在当前请求横跳）");
        assertEquals(0, governor.failCount());
    }

    @Test
    void degradableFailuresBelowThreshold_remainPrimary() {
        governor.recordPrimaryFailure(Kind.TIMEOUT);
        assertEquals(TryonRouteGovernor.State.PRIMARY, governor.state());
        assertEquals(1, governor.failCount());
        assertFalse(governor.shouldUseStandby());
    }

    @Test
    void degradableFailuresReachingThreshold_routeToStandbyImmediately() {
        governor.recordPrimaryFailure(Kind.RATE_LIMIT_429);
        governor.recordPrimaryFailure(Kind.UPSTREAM_5XX);

        assertEquals(TryonRouteGovernor.State.DEGRADED_STANDBY, governor.state(), "达阈应转 DEGRADED_STANDBY");
        assertTrue(governor.shouldUseStandby(),
                "达阈后后续请求立即走备：minStandbySeconds 只约束回切，不约束切备（S3 §2.4/§2.5）");
    }

    @Test
    void standbyRouteDoesNotWaitForCooldown() {
        governor.recordPrimaryFailure(Kind.TIMEOUT);
        governor.recordPrimaryFailure(Kind.TIMEOUT);

        assertTrue(governor.shouldUseStandby(), "降级时刻即应可走备，无需等 180s 冷却");
        advance(180_000L);
        assertTrue(governor.shouldUseStandby(), "冷却过后仍在备，直到回切");
    }

    @Test
    void quotaExhausted_neverCountsAndNeverDegrades() {
        for (int i = 0; i < 5; i++) {
            governor.recordPrimaryFailure(Kind.QUOTA_EXHAUSTED);
        }
        assertEquals(0, governor.failCount(), "欠费错误禁止累计降级计数（D5）");
        assertEquals(TryonRouteGovernor.State.PRIMARY, governor.state(), "欠费不触发跨块降级");
        assertFalse(governor.shouldUseStandby());
    }

    @Test
    void auth401_notCounted_whenAuthFailDegradeFalse() {
        governor.recordPrimaryFailure(Kind.AUTH_401);
        governor.recordPrimaryFailure(Kind.AUTH_401);
        assertEquals(0, governor.failCount(), "authFailDegrade=false 时 401 不计入降级");
        assertEquals(TryonRouteGovernor.State.PRIMARY, governor.state());
    }

    @Test
    void otherUnclassified_notCounted() {
        governor.recordPrimaryFailure(Kind.OTHER);
        governor.recordPrimaryFailure(null);
        assertEquals(0, governor.failCount());
        assertEquals(TryonRouteGovernor.State.PRIMARY, governor.state());
    }

    @Test
    void successClearsFailCountButDoesNotAutoRecoverPrimary() {
        governor.recordPrimaryFailure(Kind.TIMEOUT);
        governor.recordPrimaryFailure(Kind.UPSTREAM_5XX);
        assertEquals(TryonRouteGovernor.State.DEGRADED_STANDBY, governor.state());

        governor.recordPrimarySuccess();
        assertEquals(0, governor.failCount(), "真实成功清零失败计数");
        assertEquals(1, governor.successStreak());
        assertEquals(TryonRouteGovernor.State.DEGRADED_STANDBY, governor.state(),
                "D4：默认不自动回主，保持降级态等待手动回切");
        assertFalse(governor.shouldAutoRecover(), "默认关闭自动回切建议");
    }

    @Test
    void manualRecover_resetsToPrimaryAndClearsCounters() {
        governor.recordPrimaryFailure(Kind.TIMEOUT);
        governor.recordPrimaryFailure(Kind.UPSTREAM_5XX);
        governor.recordPrimarySuccess();

        governor.manualRecover("ops 确认主恢复");
        assertEquals(TryonRouteGovernor.State.PRIMARY, governor.state());
        assertEquals(0, governor.failCount());
        assertEquals(0, governor.successStreak());
        assertFalse(governor.shouldUseStandby());
    }

    @Test
    void autoRecoverRequiresBothCooldownAndStreak() {
        TryonRouteGovernor auto = new TryonRouteGovernor(2, 180, false, true, 3, () -> clock[0]);
        auto.recordPrimaryFailure(Kind.TIMEOUT);
        auto.recordPrimaryFailure(Kind.UPSTREAM_5XX);
        for (int i = 0; i < 3; i++) {
            auto.recordPrimarySuccess();
        }
        assertFalse(auto.shouldAutoRecover(), "冷却未过：即使 streak 达标也不建议回切（S3 §2.5 时间门）");

        advance(180_000L);
        assertTrue(auto.shouldAutoRecover(), "冷却 + streak 双门满足才给出回切建议");
        assertEquals(TryonRouteGovernor.State.DEGRADED_STANDBY, auto.state(),
                "建议不直接执行状态迁移，回切由协调层决定（D4 手动为主）");
    }
}
