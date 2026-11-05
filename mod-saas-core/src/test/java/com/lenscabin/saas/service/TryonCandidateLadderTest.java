package com.lenscabin.saas.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

/**
 * S2 §6：候选梯队读取器单测（纯解析，不启 Spring、不连库）。
 */
class TryonCandidateLadderTest {

    private static final String VALID = "[" +
            "{\"order\":2,\"provider\":\"zhiyun\",\"code\":\"Doubao-seedream-4.0\",\"keyRef\":\"tryon.zy.cand2.key\",\"enabled\":true,\"verified\":true}," +
            "{\"order\":1,\"provider\":\"zhiyun\",\"code\":\"Doubao-seedream-4.5\",\"keyRef\":\"tryon.zy.cand1.key\",\"enabled\":true,\"verified\":true}," +
            "{\"order\":3,\"provider\":\"zhiyun\",\"code\":\"Not-Enabled\",\"keyRef\":\"tryon.zy.cand3.key\",\"enabled\":false,\"verified\":true}," +
            "{\"order\":4,\"provider\":\"zhiyun\",\"code\":\"Not-Verified\",\"keyRef\":\"tryon.zy.cand4.key\",\"enabled\":true,\"verified\":false}," +
            "{\"order\":5,\"provider\":\"zhiyun\",\"code\":\"No-Key-Row\",\"keyRef\":\"tryon.zy.cand5.key\",\"enabled\":true,\"verified\":true}" +
            "]";

    @Test
    void parse_shouldFilterAndSortByKeyAndFlags() {
        List<TryonCandidateLadder.Candidate> out = TryonCandidateLadder.parse(VALID,
                keyRef -> "tryon.zy.cand5.key".equals(keyRef) ? null : "sk-key-" + keyRef);

        assertEquals(2, out.size(), "disabled/unverified/无key行 的候选都应被排除");
        assertEquals("Doubao-seedream-4.5", out.get(0).code(), "order=1 在前");
        assertEquals("Doubao-seedream-4.0", out.get(1).code(), "order=2 在后");
        assertEquals("sk-key-tryon.zy.cand1.key", out.get(0).key(), "keyRef 应解引用为 key 值");
        assertTrue(out.get(0).verified());
    }

    @Test
    void parse_invalidJson_shouldReturnEmpty() {
        assertTrue(TryonCandidateLadder.parse("{not-json", k -> "sk-x").isEmpty());
    }

    @Test
    void parse_nonArray_shouldReturnEmpty() {
        assertTrue(TryonCandidateLadder.parse("{\"order\":1}", k -> "sk-x").isEmpty());
    }

    @Test
    void parse_blankOrNullKeyResolution_shouldExcludeCandidate() {
        String json = "[{\"order\":1,\"provider\":\"zhiyun\",\"code\":\"M\",\"keyRef\":\"k\",\"enabled\":true,\"verified\":true}]";
        assertTrue(TryonCandidateLadder.parse(json, k -> null).isEmpty(), "keyRef 解析为 null 应排除");
        assertTrue(TryonCandidateLadder.parse(json, k -> "").isEmpty(), "keyRef 解析为空串应排除");
    }

    @Test
    void parse_emptyArray_shouldReturnEmpty() {
        assertTrue(TryonCandidateLadder.parse("[]", k -> "sk-x").isEmpty());
    }

    @Test
    void ladderStepDecision_localQuota_shouldStop() {
        assertEquals(HuoshanTryonService.StepDecision.STOP_LOCAL_QUOTA,
                HuoshanTryonService.ladderStepDecision("门店试戴额度不足，请联系商家充值"));
    }

    @Test
    void ladderStepDecision_providerQuota_shouldStop() {
        // 欠费文案由 TryonErrorClassifier.isQuotaExhaustedText 判定，任意命中即终止
        assertEquals(HuoshanTryonService.StepDecision.STOP_PROVIDER_QUOTA,
                HuoshanTryonService.ladderStepDecision("insufficient balance"));
    }

    @Test
    void ladderStepDecision_retryableErrors_shouldTryNext() {
        for (String msg : new String[]{
                "Request denied by Key Auth check. Invalid credentials",   // 401 文案
                "HTTP 500 internal error",
                "Request timeout",
                "API 429 rate limited",
                "试戴服务异常，请稍后重试"}) {
            assertEquals(HuoshanTryonService.StepDecision.NEXT,
                    HuoshanTryonService.ladderStepDecision(msg), "应尝试下一候选: " + msg);
        }
    }

    @Test
    void ladderStepDecision_nullOrEmpty_shouldTryNext() {
        assertEquals(HuoshanTryonService.StepDecision.NEXT, HuoshanTryonService.ladderStepDecision(null));
        assertEquals(HuoshanTryonService.StepDecision.NEXT, HuoshanTryonService.ladderStepDecision(""));
    }
}
