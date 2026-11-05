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
        assertEquals(TryonCandidateLadder.Candidate.P_ARK, out.get(0).protocol(),
                "未写 protocol 字段的候选默认 ark 同构协议");
    }

    @Test
    void parse_shouldCarryProtocol() {
        String json = "[" +
                "{\"order\":1,\"code\":\"A\",\"keyRef\":\"k1\",\"enabled\":true,\"verified\":true,\"protocol\":\"qwen_chat\"}," +
                "{\"order\":2,\"code\":\"B\",\"keyRef\":\"k2\",\"enabled\":true,\"verified\":true,\"protocol\":\"ark\"}," +
                "{\"order\":3,\"code\":\"C\",\"keyRef\":\"k3\",\"enabled\":true,\"verified\":true,\"protocol\":\"\"}" +
                "]";
        List<TryonCandidateLadder.Candidate> out = TryonCandidateLadder.parse(json, k -> "sk-x");
        assertEquals(3, out.size());
        assertEquals(TryonCandidateLadder.Candidate.P_QWEN_CHAT, out.get(0).protocol());
        assertEquals(TryonCandidateLadder.Candidate.P_ARK, out.get(1).protocol());
        assertEquals(TryonCandidateLadder.Candidate.P_ARK, out.get(2).protocol(), "空 protocol 兜底 ark");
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

    @Test
    void ladderStepDecision_gatewayArrears_shouldStop() {
        // 智云网关欠费报文（2026-11-05 生产实测，纯文本 401）：归入供应商欠费，终止不替付（坑 #209）
        assertEquals(HuoshanTryonService.StepDecision.STOP_PROVIDER_QUOTA,
                HuoshanTryonService.ladderStepDecision(
                        "Request denied by Key Auth check. Consumer account is in arrears"));
    }

    @Test
    void qwenChatImage_shouldExtractUrlFromRealResponseShape() {
        // 2026-11-05 生产实测响应结构（截断）：output.choices[0].message.content[].image
        String body = "{\"output\":{\"choices\":[{\"finish_reason\":\"stop\",\"message\":{\"content\":[" +
                "{\"image\":\"https://dashscope-0484.oss-accelerate.aliyuncs.com/7d/52/x.jpg\"}" +
                "]}}]},\"usage\":{},\"request_id\":\"abc-123\"}";
        com.fasterxml.jackson.databind.JsonNode root =
                TryonCandidateLadderTestJson.parse(body);
        assertEquals("https://dashscope-0484.oss-accelerate.aliyuncs.com/7d/52/x.jpg",
                HuoshanTryonService.qwenChatImage(root));
    }

    @Test
    void qwenChatImage_shouldHandleDataUriAndSkipTextItems() {
        String body = "{\"output\":{\"choices\":[{\"message\":{\"content\":[" +
                "{\"text\":\"正在生成\"},{\"image\":\"data:image/png;base64,AAAA\"}]}}]}}";
        assertEquals("data:image/png;base64,AAAA",
                HuoshanTryonService.qwenChatImage(TryonCandidateLadderTestJson.parse(body)));
    }

    @Test
    void qwenChatImage_missingOrMalformed_shouldReturnNull() {
        assertNull(HuoshanTryonService.qwenChatImage(TryonCandidateLadderTestJson.parse("{}")));
        assertNull(HuoshanTryonService.qwenChatImage(
                TryonCandidateLadderTestJson.parse("{\"output\":{\"choices\":[{\"message\":{\"content\":[]}}]}}")));
        assertNull(HuoshanTryonService.qwenChatImage(
                TryonCandidateLadderTestJson.parse("{\"output\":{\"choices\":[{\"message\":{\"content\":[" +
                        "{\"text\":\"只有文字\"}]}}]}}")));
    }
}

/** 测试内 JSON 小工具（避免每个用例各建 ObjectMapper）。 */
final class TryonCandidateLadderTestJson {
    private static final com.fasterxml.jackson.databind.ObjectMapper M =
            new com.fasterxml.jackson.databind.ObjectMapper();

    private TryonCandidateLadderTestJson() {
    }

    static com.fasterxml.jackson.databind.JsonNode parse(String s) {
        try {
            return M.readTree(s);
        } catch (Exception e) {
            throw new IllegalArgumentException(e);
        }
    }
}
