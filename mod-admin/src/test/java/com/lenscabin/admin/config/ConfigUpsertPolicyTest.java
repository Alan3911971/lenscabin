package com.lenscabin.admin.config;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * {@link ConfigUpsertPolicy} 纯离线单测：不起 Spring、不连库、不打外部服务。
 * 覆盖双闸门：G1 既有键一律 UPDATE；G2 精确白名单 INSERT；其余 REJECT。
 */
class ConfigUpsertPolicyTest {

    // B1 文本主块七键（含视觉通道三键）：当前允许「首次新建」的精确键
    private static final String[] B1_KEYS = {
            "ai.omniroute.api_url",
            "ai.omniroute.model",
            "ai.omniroute.api_key",
            "ai.omniroute.timeout",
            "ai.omniroute.vision.api_url",
            "ai.omniroute.vision.model",
            "ai.omniroute.vision.api_key"
    };

    @Test
    void b1Keys_areAllowedForInsert_whenAbsent() {
        for (String key : B1_KEYS) {
            assertTrue(ConfigUpsertPolicy.allowsNew(key), "应允许新建: " + key);
            assertEquals(ConfigUpsertPolicy.Decision.INSERT_NEW,
                    ConfigUpsertPolicy.decide(key, false), "不存在且白名单命中应 INSERT: " + key);
            assertNotNull(ConfigUpsertPolicy.descriptionOf(key), "应带后台说明: " + key);
            assertFalse(ConfigUpsertPolicy.descriptionOf(key).isBlank());
        }
        assertEquals(16, ConfigUpsertPolicy.allowedNewKeyCount(),
                "白名单 = B1 文本主块七键(含视觉通道三键) + B3 试戴主备九键（P1.2-S-b/S-c 接线后开放）");
    }

    @Test
    void b3TryonStandbyKeys_areAllowedForInsert_whenAbsent() {
        // P1.2-S-b/S-c：这九键都必须被 TryonRouteService / HuoshanTryonService 真实读取，
        // 登记后后台才能在库中无行时创建它们；缺省值仍由代码回落 D17 保守初值（enabled=false）。
        String[] b3 = {
                "volc.tryon.ark.enabled",
                "tryon.standby.enabled",
                "tryon.standby.block",
                "tryon.standby.forcePrimary",
                "tryon.standby.faildownThreshold",
                "tryon.standby.minStandbySeconds",
                "tryon.standby.authFailDegrade",
                "tryon.standby.probeSuccessStreak",
                "tryon.standby.autoFailbackEnabled"
        };
        for (String key : b3) {
            assertTrue(ConfigUpsertPolicy.allowsNew(key), "应允许新建: " + key);
            assertEquals(ConfigUpsertPolicy.Decision.INSERT_NEW,
                    ConfigUpsertPolicy.decide(key, false), "不存在且白名单命中应 INSERT: " + key);
            assertNotNull(ConfigUpsertPolicy.descriptionOf(key), "应带后台说明: " + key);
            assertFalse(ConfigUpsertPolicy.descriptionOf(key).isBlank(), "说明不得为空: " + key);
        }
    }

    @Test
    void existingKeys_alwaysUpdate_regardlessOfAllowlist() {
        // G1：即使不在新建白名单，只要库中已存在，就走更新，不被白名单拦截（零回归保护）
        String[] existingButUnlisted = {
                "huoshan.access_key",
                "huoshan.secret_key",
                "geo.provider.active",
                "ai.brand.name",
                "ai.schedule.enabled",
                "quota.tryon.price",
                "ai.video.api_url"
        };
        for (String key : existingButUnlisted) {
            assertEquals(ConfigUpsertPolicy.Decision.UPDATE_EXISTING,
                    ConfigUpsertPolicy.decide(key, true), "已存在应更新: " + key);
        }
        // B1 键若已存在，也走更新而非重复插入
        assertEquals(ConfigUpsertPolicy.Decision.UPDATE_EXISTING,
                ConfigUpsertPolicy.decide("ai.omniroute.model", true));
    }

    @Test
    void redLineAndDeferredKeys_areRejected_whenAbsent() {
        // 红线：自动 failback / 欠费替付 / 视频扣费开关，禁止落库
        String[] rejected = {
                "failback.auto.enabled",
                "balance.failover.enabled",
                "video.billing.enabled",
                // B6 视频备块（D13 默认关）
                "video.standby.enabled",
                // B4 火山文本独立块（待 D7/D9）
                "volc.text.omniroute.api_url",
                "volc.text.omniroute.model",
                "volc.text.omniroute.api_key",
                "volc.text.omniroute.timeout",
                // B3 智云试戴凭证（待 P3 实测）
                "tryon.zy.api_url",
                "tryon.zy.api_key",
                "tryon.zy.model",
                // B2 智云候选梯队（保守档先不登记，待 S2 结构定稿）
                "tryon.candidates.json",
                // B5 视频参数（待 D11，本期只存不读也未开放）
                "ai.video.duration",
                "ai.video.ratio"
        };
        for (String key : rejected) {
            assertFalse(ConfigUpsertPolicy.allowsNew(key), "不应允许新建: " + key);
            assertEquals(ConfigUpsertPolicy.Decision.REJECT_UNLISTED,
                    ConfigUpsertPolicy.decide(key, false), "未登记且不存在应拒绝: " + key);
            assertNull(ConfigUpsertPolicy.descriptionOf(key), "未登记键不应有登记说明: " + key);
        }
    }

    @Test
    void prefixWildcard_isNotAllowed() {
        // 精确键语义：ai.omniroute 前缀下未列出的子键不得被前缀通配放行；任意 ai.* 新键不得放行
        assertFalse(ConfigUpsertPolicy.allowsNew("ai.omniroute.unknown_subkey"));
        assertFalse(ConfigUpsertPolicy.allowsNew("ai.brand.unknown"));
        assertFalse(ConfigUpsertPolicy.allowsNew("huoshan.unknown_credential"));
        assertEquals(ConfigUpsertPolicy.Decision.REJECT_UNLISTED,
                ConfigUpsertPolicy.decide("ai.omniroute.unknown_subkey", false));
    }

    @Test
    void nullOrBlankKey_isRejectedWithoutException() {
        assertFalse(ConfigUpsertPolicy.allowsNew(null));
        assertFalse(ConfigUpsertPolicy.allowsNew(""));
        assertFalse(ConfigUpsertPolicy.allowsNew("   "));
        assertEquals(ConfigUpsertPolicy.Decision.REJECT_UNLISTED, ConfigUpsertPolicy.decide(null, false));
        assertEquals(ConfigUpsertPolicy.Decision.REJECT_UNLISTED, ConfigUpsertPolicy.decide("", false));
        assertEquals(ConfigUpsertPolicy.Decision.REJECT_UNLISTED, ConfigUpsertPolicy.decide("  ", false));
        assertNull(ConfigUpsertPolicy.descriptionOf(null));
    }
}
