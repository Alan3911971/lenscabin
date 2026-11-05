package com.lenscabin.saas.service;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

/**
 * 2026-11-05 修正：梯队 provider 分流单测。
 *
 * <p>背景：改造前 {@code tryOnLadder} 只按 protocol 分流、两家上游都硬编码打智云网关，
 * {@code provider} 字段解析后从未使用 —— 导致「火山直连」在梯队里不可达。
 * 本测试锁定「provider → 通道」的纯函数行为，与网络无关。</p>
 */
class TryonLadderChannelTest {

    @Test
    void volcProvider_shouldRouteToArkWithoutGateway() {
        assertEquals(HuoshanTryonService.LadderChannel.VOLC,
                HuoshanTryonService.ladderChannel("volc", "ark"));
        assertEquals(HuoshanTryonService.LadderChannel.VOLC,
                HuoshanTryonService.ladderChannel("volc", null),
                "火山直连与 protocol 无关，缺省也是 VOLC");
    }

    @Test
    void volcAliases_shouldBeCaseInsensitiveAndTrimmed() {
        for (String p : new String[]{"VOLC", "Ark", "ark", "huoshan", "VolcEngine", " volc "}) {
            assertEquals(HuoshanTryonService.LadderChannel.VOLC,
                    HuoshanTryonService.ladderChannel(p, "ark"), "provider=" + p + " 应判为火山直连");
        }
    }

    @Test
    void zhiyunProvider_shouldRouteToGatewayByProtocol() {
        assertEquals(HuoshanTryonService.LadderChannel.ZY_QWEN_CHAT,
                HuoshanTryonService.ladderChannel("zhiyun", "qwen_chat"));
        assertEquals(HuoshanTryonService.LadderChannel.ZY_ARK,
                HuoshanTryonService.ladderChannel("zhiyun", "ark"));
        assertEquals(HuoshanTryonService.LadderChannel.ZY_ARK,
                HuoshanTryonService.ladderChannel("zhiyun", null));
    }

    @Test
    void missingProvider_shouldDefaultToZhiyunGateway() {
        assertEquals(HuoshanTryonService.LadderChannel.ZY_QWEN_CHAT,
                HuoshanTryonService.ladderChannel(null, "qwen_chat"));
        assertEquals(HuoshanTryonService.LadderChannel.ZY_ARK,
                HuoshanTryonService.ladderChannel(null, null));
        assertEquals(HuoshanTryonService.LadderChannel.ZY_ARK,
                HuoshanTryonService.ladderChannel("  ", "ark"));
    }

    @Test
    void volcWinsOverQwenProtocol_soProviderIsAuthoritative() {
        assertEquals(HuoshanTryonService.LadderChannel.VOLC,
                HuoshanTryonService.ladderChannel("volc", "qwen_chat"),
                "provider 优先于 protocol：火山直连不支持 qwen_chat 形状，按 VOLC 处理");
    }

    @Test
    void candidateIsVolc_shouldMatchProviderAliases() {
        assertTrue(new TryonCandidateLadder.Candidate(1, "volc", "doubao-seedream-4-0-250828",
                "huoshan.ark_api_key", "k", true, true, "ark").isVolc());
        assertTrue(new TryonCandidateLadder.Candidate(1, "Ark", "m", "r", "k", true, true, "ark").isVolc());
        assertFalse(new TryonCandidateLadder.Candidate(1, "zhiyun", "Doubao-seedream-4.5",
                "tryon.zy.cand1.key", "k", true, true, "ark").isVolc());
        assertFalse(new TryonCandidateLadder.Candidate(1, null, "m", "r", "k", true, true, "ark").isVolc());
    }

    @Test
    void parse_shouldKeepVolcCandidatesAlongsideZhiyun() {
        String raw = "[" +
                "{\"order\":1,\"provider\":\"volc\",\"code\":\"doubao-seedream-4-0-250828\",\"keyRef\":\"huoshan.ark_api_key\",\"enabled\":true,\"verified\":true}," +
                "{\"order\":2,\"provider\":\"zhiyun\",\"code\":\"Doubao-seedream-4.5\",\"keyRef\":\"tryon.zy.cand1.key\",\"enabled\":true,\"verified\":true}" +
                "]";
        var out = TryonCandidateLadder.parse(raw, keyRef -> "key-of-" + keyRef);
        assertEquals(2, out.size(), "两家候选应共存于同一梯队");
        assertTrue(out.get(0).isVolc(), "order=1 是火山直连");
        assertFalse(out.get(1).isVolc(), "order=2 是智云网关");
    }
}
