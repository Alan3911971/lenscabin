package com.lenscabin.saas.ai.route;

import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P1 · 块身份/钱包域、候选可用规则、同 provider 梯队纯规则单测（纯 JUnit5，无 Spring / 无 DB / 无网络）。
 */
class AiRouteModelRulesTest {

    // ---------- ProviderBlock：三线分离 + 独立钱包域 ----------

    @Test
    void walletDomain_zyAndVolcTryonAreSeparate() {
        assertFalse(ProviderBlock.sharesWallet(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON));
        assertEquals("zy_tryon", ProviderBlock.ZY_TRYON.walletDomain());
        assertEquals("volc_tryon", ProviderBlock.VOLC_TRYON.walletDomain());
    }

    @Test
    void walletDomain_volcThreeLinesAreIndependent() {
        assertFalse(ProviderBlock.sharesWallet(ProviderBlock.VOLC_TRYON, ProviderBlock.VOLC_TEXT));
        assertFalse(ProviderBlock.sharesWallet(ProviderBlock.VOLC_TEXT, ProviderBlock.VOLC_VIDEO));
        assertFalse(ProviderBlock.sharesWallet(ProviderBlock.VOLC_TRYON, ProviderBlock.VOLC_VIDEO));
    }

    @Test
    void sameLineDoesNotImplySameWallet() {
        assertTrue(ProviderBlock.sameLine(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON));
        assertFalse(ProviderBlock.sharesWallet(ProviderBlock.ZY_TRYON, ProviderBlock.VOLC_TRYON));
        assertEquals(ProviderBlock.Line.TEXT, ProviderBlock.TEXT_OMNI.line());
    }

    @Test
    void walletAndLine_nullSafety() {
        assertFalse(ProviderBlock.sharesWallet(null, ProviderBlock.ZY_TRYON));
        assertFalse(ProviderBlock.sameLine(null, null));
    }

    @Test
    void fromCode_matchesRegisteredBlockExactly() {
        assertEquals(ProviderBlock.ZY_TRYON, ProviderBlock.fromCode("zy_tryon"));
        assertEquals(ProviderBlock.VOLC_TRYON, ProviderBlock.fromCode("volc_tryon"));
        assertEquals(ProviderBlock.TEXT_OMNI, ProviderBlock.fromCode("text_omni"));
    }

    @Test
    void fromCode_blankOrUnknown_returnsNullWithoutFuzzyFallback() {
        assertNull(ProviderBlock.fromCode(null));
        assertNull(ProviderBlock.fromCode(""));
        assertNull(ProviderBlock.fromCode("  "));
        assertNull(ProviderBlock.fromCode("volc_unknown"));
        assertNull(ProviderBlock.fromCode("zy_tryon "), "尾随空格不做 trim 容错，避免模糊归一");
        assertNull(ProviderBlock.fromCode("ZY_TRYON"), "区分大小写，不向大写名称静默回落");
    }

    // ---------- CandidateModel：点亮门槛 ----------

    @Test
    void usableRequiresBothEnabledAndVerified() {
        assertTrue(new CandidateModel(1, "zhiyun", "seedream-x", "ref.k", true, true).isUsable());
        assertFalse(new CandidateModel(1, "zhiyun", "seedream-x", "ref.k", true, false).isUsable());
        assertFalse(new CandidateModel(1, "zhiyun", "seedream-x", "ref.k", false, true).isUsable());
        assertFalse(new CandidateModel(1, "zhiyun", "seedream-x", "ref.k", false, false).isUsable());
    }

    @Test
    void constructorRejectsBadOrderAndNullCode() {
        assertThrows(IllegalArgumentException.class,
                () -> new CandidateModel(0, "zhiyun", "code", "ref.k", true, true));
        assertThrows(NullPointerException.class,
                () -> new CandidateModel(1, "zhiyun", null, "ref.k", true, true));
    }

    // ---------- CandidateLadder：同 provider 有序梯队 ----------

    @Test
    void ladder_picksFirstUsableInOrder() {
        CandidateModel pending = CandidateModel.of(1, "zhiyun", "model-a", "ref.a", true, false);
        CandidateModel ready = CandidateModel.of(2, "zhiyun", "model-b", "ref.b", true, true);
        CandidateLadder ladder = CandidateLadder.forProvider("zhiyun", List.of(ready, pending));

        Optional<CandidateModel> first = ladder.firstUsable();
        assertTrue(first.isPresent());
        assertEquals("model-b", first.get().modelCode());
        assertEquals(2, ladder.rankOf("model-b"));
        assertEquals(-1, ladder.rankOf("missing"));
    }

    @Test
    void ladder_emptyWhenNothingVerified() {
        CandidateModel pending = CandidateModel.of(1, "zhiyun", "model-a", "ref.a", true, false);
        CandidateLadder ladder = CandidateLadder.forProvider("zhiyun", List.of(pending));
        assertFalse(ladder.anyUsable());
        assertTrue(ladder.firstUsable().isEmpty());
    }

    @Test
    void ladder_rejectsMixedProvider() {
        CandidateModel zy = CandidateModel.of(1, "zhiyun", "a", "r", true, true);
        CandidateModel volc = CandidateModel.of(2, "volc", "b", "r", true, true);
        assertThrows(IllegalArgumentException.class,
                () -> CandidateLadder.forProvider("zhiyun", List.of(zy, volc)));
    }

    @Test
    void ladder_rejectsDuplicateOrder() {
        CandidateModel a = CandidateModel.of(1, "zhiyun", "a", "r", true, true);
        CandidateModel b = CandidateModel.of(1, "zhiyun", "b", "r", true, true);
        assertThrows(IllegalArgumentException.class,
                () -> CandidateLadder.forProvider("zhiyun", List.of(a, b)));
    }

    @Test
    void ladder_emptyInputIsSafe() {
        CandidateLadder ladder = CandidateLadder.forProvider("zhiyun", List.of());
        assertFalse(ladder.anyUsable());
        assertTrue(ladder.ordered().isEmpty());
    }
}
