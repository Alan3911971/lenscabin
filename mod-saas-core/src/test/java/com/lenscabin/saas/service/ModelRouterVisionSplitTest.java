package com.lenscabin.saas.service;

import org.junit.jupiter.api.Test;

import java.util.HashMap;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;

/**
 * 视觉通道隔离守卫（LC-AI-TEXT-DEEPSEEK-1105 配套）。
 *
 * <p>文本通道 ai.omniroute.* 可切到无视觉能力的模型（如 deepseek）；此时多模态请求
 * （图片/PDF）必须仍走有视觉能力的模型（火山 doubao），否则数字员工/商家 Agent 的上传场景
 * 会 100% 失败。视觉通道未单独配置时回落到文本通道（保持历史行为，切换前零影响）。</p>
 *
 * <p>手法：ConfigRouter 只重写 rawConfig（那段读 DB 的），其余走真实代码，纯 JUnit 不启 Spring。</p>
 */
class ModelRouterVisionSplitTest {

    private static class ConfigRouter extends ModelRouterService {
        private final Map<String, String> cfg;

        ConfigRouter(Map<String, String> cfg) {
            super(null, null, null, null, null);
            this.cfg = cfg;
        }

        @Override
        protected String rawConfig(String key) {
            return cfg.get(key);
        }
    }

    @Test
    void visionFallsBackToTextWhenUnset() {
        Map<String, String> cfg = new HashMap<>();
        cfg.put("ai.omniroute.api_url", "TEXT_URL");
        cfg.put("ai.omniroute.model", "deepseek-v4.1-flash");
        cfg.put("ai.omniroute.api_key", "TEXT_KEY");
        ConfigRouter r = new ConfigRouter(cfg);

        // 视觉通道未配置 → 回落到文本通道（历史行为不变）
        assertEquals("TEXT_URL", r.getVisionApiUrl());
        assertEquals("deepseek-v4.1-flash", r.getVisionModel());
        assertEquals("TEXT_KEY", r.getVisionApiKey());
    }

    @Test
    void visionIsolatedWhenConfigured() {
        Map<String, String> cfg = new HashMap<>();
        cfg.put("ai.omniroute.api_url", "TEXT_URL");
        cfg.put("ai.omniroute.model", "deepseek-v4.1-flash");
        cfg.put("ai.omniroute.api_key", "TEXT_KEY");
        cfg.put("ai.omniroute.vision.api_url", "VISION_URL");
        cfg.put("ai.omniroute.vision.model", "doubao-seed-2-1-turbo-260628");
        cfg.put("ai.omniroute.vision.api_key", "VISION_KEY");
        ConfigRouter r = new ConfigRouter(cfg);

        // 文本通道保持 deepseek（用户「文字用 deepseek」）
        assertEquals("deepseek-v4.1-flash", r.getModel());
        assertEquals("TEXT_URL", r.getApiUrl());
        assertEquals("TEXT_KEY", r.getApiKey());

        // 视觉通道隔离到火山 doubao（有视觉能力）
        assertEquals("VISION_URL", r.getVisionApiUrl());
        assertEquals("doubao-seed-2-1-turbo-260628", r.getVisionModel());
        assertEquals("VISION_KEY", r.getVisionApiKey());
    }
}
