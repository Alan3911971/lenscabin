package com.lenscabin.saas.service;

import org.junit.jupiter.api.Test;

import java.net.SocketTimeoutException;

import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.AUTH_401;
import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.NOT_FOUND_404;
import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.OTHER;
import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.QUOTA_EXHAUSTED;
import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.RATE_LIMIT_429;
import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.TIMEOUT;
import static com.lenscabin.saas.service.TryonErrorClassifier.Kind.UPSTREAM_5XX;
import static com.lenscabin.saas.service.TryonErrorClassifier.classify;
import static com.lenscabin.saas.service.TryonErrorClassifier.isDegradable;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1.2-S-a：错误分类器规则单测（纯静态、不发网、不触库）。
 * 固化 D5：欠费恒不可降级；白名单仅限 超时/5xx/429/404/401。
 */
class TryonErrorClassifierTest {

    @Test
    void http429_isRateLimitAndDegradable() {
        assertEquals(RATE_LIMIT_429, classify(429, null, ""));
        assertTrue(isDegradable(RATE_LIMIT_429));
    }

    @Test
    void http5xx_isUpstreamAndDegradable() {
        assertEquals(UPSTREAM_5XX, classify(503, null, ""));
        assertTrue(isDegradable(UPSTREAM_5XX));
    }

    @Test
    void http404_isNotFoundAndDegradable() {
        assertEquals(NOT_FOUND_404, classify(404, null, ""));
        assertTrue(isDegradable(NOT_FOUND_404));
    }

    @Test
    void http401_isAuthAndDegradable() {
        assertEquals(AUTH_401, classify(401, null, ""));
        assertTrue(isDegradable(AUTH_401));
    }

    @Test
    void timeoutException_isTimeoutAndDegradable() {
        assertEquals(TIMEOUT, classify(null, new SocketTimeoutException("read timed out"), null));
        assertTrue(isDegradable(TIMEOUT));
    }

    @Test
    void quotaText_cn_isQuotaExhaustedAndNotDegradable() {
        assertEquals(QUOTA_EXHAUSTED, classify(null, null, "余额不足，请充值"));
        assertFalse(isDegradable(QUOTA_EXHAUSTED));
    }

    @Test
    void quotaText_en_isQuotaExhaustedAndNotDegradable() {
        assertEquals(QUOTA_EXHAUSTED, classify(null, null, "insufficient balance on account"));
        assertFalse(isDegradable(classify(null, null, "quota exceeded")));
    }

    @Test
    void quotaText_takesPrecedenceOver429_andStaysNonDegradable() {
        // 即使状态码为 429，只要文案是欠费，按阻断优先判为欠费，禁止降级（D5）。
        assertEquals(QUOTA_EXHAUSTED, classify(429, null, "余额不足"));
        assertFalse(isDegradable(QUOTA_EXHAUSTED));
    }

    @Test
    void http429WithoutQuotaText_isRateLimit_notQuota() {
        // 限流文案不得被误判为欠费。
        assertEquals(RATE_LIMIT_429, classify(429, null, "rate limit exceeded"));
        assertTrue(isDegradable(RATE_LIMIT_429));
    }

    @Test
    void http403_isOther_andNotDegradable_conservative() {
        assertEquals(OTHER, classify(403, null, ""));
        assertFalse(isDegradable(OTHER));
    }

    @Test
    void unknownError_isOther_andNotDegradable() {
        assertEquals(OTHER, classify(null, null, "some unexpected biz error"));
        assertFalse(isDegradable(OTHER));
    }

    @Test
    void nullKind_isNotDegradable() {
        assertFalse(isDegradable(null));
    }

    @Test
    void quotaKeywordVariants_allNonDegradable() {
        // 欠费词表完整性（阶段 1 统一判定复用同一词表）：任一词命中即阻断、恒不可降级。
        for (String text : new String[]{"额度不足", "insufficient_quota", "no enough balance"}) {
            assertEquals(QUOTA_EXHAUSTED, classify(null, null, text), text);
            assertFalse(isDegradable(classify(null, null, text)), text);
        }
    }

    @Test
    void rateLimitText_notRecognizedAsQuota() {
        // 阶段 1 回归锁：限流文案不得命中欠费判定（不触发换号 / 充值误导）。
        assertFalse(TryonErrorClassifier.isQuotaExhaustedText("429 Too Many Requests, rate limit exceeded"));
        assertFalse(TryonErrorClassifier.isQuotaExhaustedText("too many requests, 请求过于频繁"));
    }

    @Test
    void realQuotaTextsStillMatchedAfterSplit() {
        assertTrue(TryonErrorClassifier.isQuotaExhaustedText("余额不足，请充值"));
        assertTrue(TryonErrorClassifier.isQuotaExhaustedText("额度不足"));
        assertTrue(TryonErrorClassifier.isQuotaExhaustedText("insufficient balance on account"));
        assertTrue(TryonErrorClassifier.isQuotaExhaustedText("quota exceeded"));
    }

    @Test
    void mixedQuotaAndRateLimitText_stillQuota() {
        // 混合文案只要含欠费词，仍按欠费阻断优先处理。
        assertTrue(TryonErrorClassifier.isQuotaExhaustedText("余额不足 (http 429 rate limited)"));
    }

    @Test
    void blankOrNullQuotaText_false() {
        assertFalse(TryonErrorClassifier.isQuotaExhaustedText(null));
        assertFalse(TryonErrorClassifier.isQuotaExhaustedText(""));
    }
}
