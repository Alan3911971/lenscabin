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

    // ── 2026-11-05 14:06 用户口径：默认哪家就按哪家的配置放行 ──────────────────────

    @Test
    void missingProvider_shouldFollowDefaultVendor() {
        assertEquals(HuoshanTryonService.LadderChannel.VOLC,
                HuoshanTryonService.ladderChannel(null, "ark", true),
                "默认火山时，未标注 provider 的候选按火山直连走");
        assertEquals(HuoshanTryonService.LadderChannel.ZY_ARK,
                HuoshanTryonService.ladderChannel("", "ark", false),
                "默认智云时，未标注 provider 的候选按智云网关走");
        assertEquals(HuoshanTryonService.LadderChannel.ZY_QWEN_CHAT,
                HuoshanTryonService.ladderChannel(null, "qwen_chat", false));
    }

    @Test
    void explicitProvider_shouldWinOverDefaultVendor() {
        assertEquals(HuoshanTryonService.LadderChannel.ZY_ARK,
                HuoshanTryonService.ladderChannel("zhiyun", "ark", true),
                "显式 provider 优先于默认供应商（过滤层会把跨家候选挡掉）");
        assertEquals(HuoshanTryonService.LadderChannel.VOLC,
                HuoshanTryonService.ladderChannel("volc", "ark", false));
    }

    @Test
    void candidateFitsVendor_shouldRejectCrossVendorOnly() {
        assertTrue(HuoshanTryonService.candidateFitsVendor(null, false), "未标注 → 跟随默认，总是适配");
        assertTrue(HuoshanTryonService.candidateFitsVendor("  ", true), "空白 → 跟随默认");
        assertTrue(HuoshanTryonService.candidateFitsVendor("zhiyun", false));
        assertTrue(HuoshanTryonService.candidateFitsVendor("volc", true));
        assertFalse(HuoshanTryonService.candidateFitsVendor("volc", false), "默认智云时火山候选必须跳过（D5 不跨钱包）");
        assertFalse(HuoshanTryonService.candidateFitsVendor("huoshan", false));
        assertFalse(HuoshanTryonService.candidateFitsVendor("zhiyun", true), "默认火山时智云候选必须跳过");
    }

    @Test
    void pickLadderKey_shouldPreferProviderConfigOverCandidateKey() {
        assertEquals("cfg-key", HuoshanTryonService.pickLadderKey("cfg-key", "cand-key", "vendor-key"),
                "后台给该模型配了 key → 用配置（「全部根据智云的配置放行」）");
        assertEquals("cand-key", HuoshanTryonService.pickLadderKey("", "cand-key", "vendor-key"),
                "配置里没这个模型 → 用候选独立 key");
        assertEquals("vendor-key", HuoshanTryonService.pickLadderKey(null, "  ", "vendor-key"),
                "都没有 → 回落该供应商默认 key");
        assertEquals("", HuoshanTryonService.pickLadderKey(null, null, null), "全空 → 空串（调用方跳过候选）");
        assertEquals("trimmed", HuoshanTryonService.pickLadderKey("  trimmed  ", "x", "y"));
    }

    @Test
    void parse_shouldAllowMissingKeyRef_asProviderConfigPlaceholder() {
        String raw = "[{\"order\":1,\"code\":\"Doubao-seedream-4.5\",\"enabled\":true,\"verified\":true}]";
        var out = TryonCandidateLadder.parse(raw, keyRef -> {
            fail("keyRef 缺省时不应去解析 key");
            return null;
        });
        assertEquals(1, out.size(), "keyRef 缺省 = 按 provider 配置放行，不应被排除");
        assertEquals("", out.get(0).key());
        assertFalse(out.get(0).hasProvider(), "provider 缺省 → 跟随默认供应商");
    }

    @Test
    void parse_shouldStillDropCandidateWhoseExplicitKeyRefIsMissing() {
        String raw = "[{\"order\":1,\"provider\":\"zhiyun\",\"code\":\"X\",\"keyRef\":\"tryon.zy.gone.key\",\"enabled\":true,\"verified\":true}]";
        var out = TryonCandidateLadder.parse(raw, keyRef -> null);
        assertTrue(out.isEmpty(), "显式写了 keyRef 却取不到 key → 配置错，排除该候选");
    }

    @Test
    void isVolcDefault_shouldTrustActiveProviderOverKeyPresence() {
        assertFalse(HuoshanTryonService.isVolcDefault("model_seller", "zy-key"), "active=model_seller 即智云");
        assertFalse(HuoshanTryonService.isVolcDefault(" Model_Seller ", null), "大小写/空格不敏感，且优先于 key 是否存在");
        assertTrue(HuoshanTryonService.isVolcDefault("volc", "zy-key"), "active=volc 即火山，哪怕智云 key 还在");
        assertFalse(HuoshanTryonService.isVolcDefault("", "zy-key"), "active 未配置时按 zyApiKey 是否注入兜底");
        assertTrue(HuoshanTryonService.isVolcDefault(null, ""), "都空 → 火山");
    }
}
