package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.ConfigUpsertPolicy;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * P2 展示层归组与草稿键的离线单测（不启 Spring、不连库）。
 *
 * <p>锁死两件事：
 * <ol>
 *   <li>{@code tryon.*} / {@code volc.tryon.*} 必须落到「试戴主备治理」，且不能被
 *       {@code huoshan.} / {@code volcengine.} / {@code ai.} 抢先归组（顺序写错会静默错位）；</li>
 *   <li>白名单键视图只读、不可被调用方增删（防止运行时被注入未登记键）。</li>
 * </ol>
 */
class SaasConfigGroupingTest {

    @Test
    @DisplayName("试戴主备治理键单独归组，且不与火山/文本组串味")
    void tryonGovernanceKeys_groupedSeparately() {
        assertEquals("试戴主备治理", SaasConfigController.groupOf("volc.tryon.ark.enabled"));
        assertEquals("试戴主备治理", SaasConfigController.groupOf("tryon.standby.enabled"));
        assertEquals("试戴主备治理", SaasConfigController.groupOf("tryon.standby.faildownThreshold"));
        assertEquals("试戴主备治理", SaasConfigController.groupOf("tryon.standby.autoFailbackEnabled"));

        // 相邻前缀不得被吞：火山静态凭证仍归「火山引擎」，文本仍归「AI配置」
        assertEquals("火山引擎", SaasConfigController.groupOf("huoshan.ark_api_key"));
        assertEquals("火山引擎", SaasConfigController.groupOf("volcengine.access_key"));
        assertEquals("AI配置", SaasConfigController.groupOf("ai.omniroute.model"));
        assertEquals("AI配置", SaasConfigController.groupOf("ai.video.timeout"));
        assertEquals("额度配置", SaasConfigController.groupOf("quota.store.tryon"));
        assertEquals("其他", SaasConfigController.groupOf("geo.provider.active"));
        assertEquals("其他", SaasConfigController.groupOf(null));
    }

    @Test
    @DisplayName("白名单键视图含 B3 九键且只读")
    void allowedNewKeys_isReadOnlyAndContainsB3() {
        Set<String> keys = ConfigUpsertPolicy.allowedNewKeys();
        assertEquals(16, keys.size(), "B1 七键(含视觉三键) + B3 九键");
        assertTrue(keys.contains("volc.tryon.ark.enabled"));
        assertTrue(keys.contains("tryon.standby.autoFailbackEnabled"));
        assertTrue(keys.contains("ai.omniroute.api_url"));

        assertThrows(UnsupportedOperationException.class, () -> keys.add("tryon.standby.injected"),
                "视图必须不可变，禁止运行时注入未登记键");
    }
}
