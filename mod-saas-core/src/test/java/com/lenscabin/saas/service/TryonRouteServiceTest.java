package com.lenscabin.saas.service;

import com.lenscabin.saas.service.TryonErrorClassifier.Kind;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.nullable;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * P1.2-S-b/S-c · 试戴治理协调层单测（纯 Mockito，不连库、不发网络）。
 *
 * <p>核心守护点：<b>治理关闭时行为与改造前完全一致</b>（恒主、不计数），
 * 以及六类错误矩阵在协调层的落地（欠费/401/未归类不推进降级，超时/5xx/429/404 才推进）。</p>
 */
class TryonRouteServiceTest {

    private final Map<String, String> cfg = new HashMap<>();
    private SaasConfigService config;
    private TryonRouteService service;

    @BeforeEach
    void setUp() {
        config = mock(SaasConfigService.class);
        // 注意：config.get(key, null) 的默认参数是 null，而 anyString() 不匹配 null，
        // 必须用 nullable(String.class)，否则桩不生效、全部回落默认值（本用例曾因此 6 例误红）。
        when(config.get(anyString(), nullable(String.class)))
                .thenAnswer(inv -> {
                    String key = inv.getArgument(0);
                    String def = inv.getArgument(1);
                    return cfg.containsKey(key) ? cfg.get(key) : def;
                });
        when(config.get(anyString())).thenReturn("");
        service = new TryonRouteService(config);
    }

    private void set(String key, String value) {
        cfg.put(key, value);
    }

    @Test
    void governanceDisabled_alwaysPrimaryAndRecordsNothing() {
        // 默认无任何配置键
        TryonRouteService.Decision d = service.decide(true);
        assertEquals(TryonRouteService.Role.PRIMARY, d.role());
        assertEquals("PURE_PRIMARY_DISABLED", d.reason());
        assertFalse(d.governanceEnabled());

        // 即使连续可控失败，关闭态也不累计、不切换（等价改造前行为）
        for (int i = 0; i < 5; i++) {
            service.onPrimaryResult(false, "API 503");
        }
        assertEquals(0, service.status(true).failCount(), "治理关闭时不写任何状态");
        assertEquals("PRIMARY", service.status(true).state());
        assertEquals(TryonRouteService.Role.PRIMARY, service.decide(true).role());
    }

    @Test
    void enabledButNoStandbyBlock_staysPrimaryAsObservationOnly() {
        set(TryonRouteService.K_ENABLED, "true");

        for (int i = 0; i < 5; i++) {
            service.onPrimaryResult(false, "API 503");
        }
        TryonRouteService.Decision d = service.decide(false);

        assertEquals(TryonRouteService.Role.PRIMARY, d.role(), "无可用备块时不得切备（G1 只观测）");
        assertEquals("NO_STANDBY_BLOCK", d.reason());
        assertEquals(5, service.status(false).failCount(), "计数仍应累计，供面板观测");
    }

    @Test
    void reachingThreshold_routesSubsequentRequestToStandby() {
        set(TryonRouteService.K_ENABLED, "true");

        service.onPrimaryResult(false, "API 503");
        assertEquals(TryonRouteService.Role.PRIMARY, service.decide(true).role(), "第 1 次失败未达阈");

        service.onPrimaryResult(false, "timeout");
        TryonRouteService.Decision d = service.decide(true);

        assertEquals(TryonRouteService.Role.STANDBY, d.role(), "达阈后后续请求切备");
        assertEquals("DEGRADED_STANDBY", d.reason());
    }

    @Test
    void quotaExhaustedNeverDegrades_evenWhenEnabled() {
        set(TryonRouteService.K_ENABLED, "true");

        for (int i = 0; i < 10; i++) {
            service.onPrimaryResult(false, "余额不足，请充值");
        }
        assertEquals(0, service.status(true).failCount(), "D5：欠费不跨块、不累计降级");
        assertEquals(TryonRouteService.Role.PRIMARY, service.decide(true).role());
    }

    @Test
    void auth401IgnoredByDefault_butCountsWhenSwitched() {
        set(TryonRouteService.K_ENABLED, "true");

        service.onPrimaryResult(false, "HTTP 401 unauthorized");
        assertEquals(0, service.status(true).failCount(), "D17 初值 authFailDegrade=false");

        set(TryonRouteService.K_AUTH_FAIL_DEGRADE, "true");
        service.onPrimaryResult(false, "HTTP 401 unauthorized");
        service.onPrimaryResult(false, "HTTP 401 unauthorized");
        assertEquals("DEGRADED_STANDBY", service.status(true).state(),
                "开关打开后 401 计入降级（重建 Governor 后重新计数）");
    }

    @Test
    void unclassifiedErrorNeverDegrades() {
        set(TryonRouteService.K_ENABLED, "true");

        for (int i = 0; i < 5; i++) {
            service.onPrimaryResult(false, "生成完成但未返回图片");
        }
        assertEquals(TryonRouteService.Role.PRIMARY, service.decide(true).role());
    }

    @Test
    void forcePrimaryLocksPrimary_evenAfterDegrade() {
        set(TryonRouteService.K_ENABLED, "true");
        service.onPrimaryResult(false, "API 503");
        service.onPrimaryResult(false, "API 503");
        assertEquals(TryonRouteService.Role.STANDBY, service.decide(true).role());

        set(TryonRouteService.K_FORCE_PRIMARY, "true");
        assertEquals(TryonRouteService.Role.PRIMARY, service.decide(true).role());
        assertEquals("FORCE_PRIMARY_LOCKED", service.decide(true).reason());
    }

    @Test
    void standbyResultDoesNotTouchPrimaryCounters() {
        set(TryonRouteService.K_ENABLED, "true");
        service.onPrimaryResult(false, "API 503");
        int before = service.status(true).failCount();

        service.onStandbyResult(false, "API 503");
        service.onStandbyResult(true, null);

        assertEquals(before, service.status(true).failCount(), "备侧结果不反向更新主失败计数");
        assertEquals(0, service.status(true).successStreak(), "备成功不得充当主成功 streak（D4 不伪造样本）");
    }

    @Test
    void manualRecover_returnsToPrimaryAndClearsCounters() {
        set(TryonRouteService.K_ENABLED, "true");
        service.onPrimaryResult(false, "API 503");
        service.onPrimaryResult(false, "API 503");
        assertEquals("DEGRADED_STANDBY", service.status(true).state());

        service.manualRecover("ops", "主已恢复");

        assertEquals("PRIMARY", service.status(true).state());
        assertEquals(0, service.status(true).failCount());
        assertEquals(0, service.status(true).successStreak());
        assertEquals(TryonRouteService.Role.PRIMARY, service.decide(true).role());
    }

    @Test
    void statusReadsThresholdsFromConfig_withSafeFallback() {
        set(TryonRouteService.K_ENABLED, "true");
        set(TryonRouteService.K_FAILDOWN_THRESHOLD, "7");
        set(TryonRouteService.K_MIN_STANDBY_SECONDS, "60");
        set(TryonRouteService.K_STANDBY_ARK_ENABLED, "true");

        TryonRouteService.Status s = service.status(true);
        assertEquals(7, s.faildownThreshold());
        assertEquals(60L, s.minStandbySeconds());
        assertTrue(service.isStandbyBlockEnabled());

        set(TryonRouteService.K_FAILDOWN_THRESHOLD, "abc");
        assertEquals(2, service.status(true).faildownThreshold(), "非法值回落 D17 初值，不抛异常");
    }

    @Test
    void classify_extractsStatusCodeFromUpstreamText() {
        assertEquals(Kind.UPSTREAM_5XX, TryonRouteService.classify("API 503"));
        assertEquals(Kind.RATE_LIMIT_429, TryonRouteService.classify("HTTP 429 too many requests"));
        assertEquals(Kind.NOT_FOUND_404, TryonRouteService.classify("API 404"));
        assertEquals(Kind.QUOTA_EXHAUSTED, TryonRouteService.classify("余额不足，请联系管理员充值"));
        assertEquals(Kind.OTHER, TryonRouteService.classify("生成完成但未返回图片"));
        assertNull(TryonRouteService.extractStatus(null));
        assertNull(TryonRouteService.extractStatus("无状态码"));
    }
}
