package com.lenscabin.saas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * AiAgentService 单元测试
 * - 使用 forceSimulate 模式（不连真实API）
 * - 验证9种Agent的模拟输出包含所有必填字段
 */
class AiAgentServiceTest {

    private AiAgentService service;

    @BeforeEach
    void setUp() {
        service = new AiAgentService(1);  // 1秒超时 + forceSimulate
        service.setForceSimulate(true);
    }

    @Test
    void call_inSimulateMode_shouldReturnSuccess() {
        AiAgentService.AgentResult result = service.call("PRODUCT", "生成商品描述", 1000);
        assertNotNull(result);
        assertTrue(result.isSuccess(), "模拟模式应返回成功");
        assertNotNull(result.getContent());
        assertEquals(500L, result.getTokensUsed(), "模拟模式固定返回500 tokens");
        assertNull(result.getError());
    }

    @Test
    void call_withProductAgent_shouldReturnValidFields() {
        AiAgentService.AgentResult result = service.call("PRODUCT", "TR90材质镜架", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertAll("PRODUCT Agent应包含所有必填字段",
            () -> assertTrue(content.contains("title")),
            () -> assertTrue(content.contains("description")),
            () -> assertTrue(content.contains("features")),
            () -> assertTrue(content.contains("targetUsers")),
            () -> assertTrue(content.contains("style"))
        );
    }

    @Test
    void call_withContentAgent_shouldReturnValidFields() {
        AiAgentService.AgentResult result = service.call("CONTENT", "写一篇夏日眼镜文章", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertAll("CONTENT Agent应包含文章字段",
            () -> assertTrue(content.contains("title")),
            () -> assertTrue(content.contains("content")),
            () -> assertTrue(content.contains("tags"))
        );
    }

    @Test
    void call_withVideoAgent_shouldReturnValidFields() {
        AiAgentService.AgentResult result = service.call("VIDEO", "新款钛合金镜架", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertAll("VIDEO Agent应包含视频脚本字段",
            () -> assertTrue(content.contains("script")),
            () -> assertTrue(content.contains("scenes")),
            () -> assertTrue(content.contains("hashtags"))
        );
    }

    @Test
    void call_withMarketingAgent_shouldReturnValidFields() {
        AiAgentService.AgentResult result = service.call("MARKETING", "开学季促销", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertAll("MARKETING Agent应包含营销方案字段",
            () -> assertTrue(content.contains("campaignName")),
            () -> assertTrue(content.contains("strategy")),
            () -> assertTrue(content.contains("channels"))
        );
    }

    @Test
    void call_withDataAgent_shouldReturnValidFields() {
        AiAgentService.AgentResult result = service.call("DATA", "本月经营数据", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertAll("DATA Agent应包含分析字段",
            () -> assertTrue(content.contains("summary")),
            () -> assertTrue(content.contains("insights")),
            () -> assertTrue(content.contains("recommendation"))
        );
    }

    @Test
    void call_withAftersaleAgent_shouldReturnValidFields() {
        AiAgentService.AgentResult result = service.call("AFTERSALE", "镜架调整问题", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertAll("AFTERSALE Agent应包含售后字段",
            () -> assertTrue(content.contains("reply")),
            () -> assertTrue(content.contains("solution")),
            () -> assertTrue(content.contains("followup"))
        );
    }

    @Test
    void call_withUnknownAgent_shouldReturnDefaultMessage() {
        AiAgentService.AgentResult result = service.call("UNKNOWN", "测试输入", 1000);

        assertTrue(result.isSuccess());
        String content = result.getContent();
        assertTrue(content.contains("message"));
        // 2026-11-01 更正：这里原本断言 content 含字面量 "input"，
        // 而 AiAgentService.simulateResult 的兜底分支返回的是
        // {"message":"Agent <type> 已处理您的请求"} —— 从来不带 input 字段。
        // 说明这条断言从写下那天起就没绿过，只因为过去都按类名过滤跑单测才没暴露。
        // 未知 Agent 真正要保证的是「不抛异常、回一句结构合法的 JSON，
        // 并把用户点名的那个类型如实带回来」，断言改成这三条。
        assertTrue(content.contains("UNKNOWN"), "兜底文案必须回显用户点名的类型，便于排查拼写错误");
        assertTrue(content.trim().startsWith("{"), "兜底返回必须是可解析的 JSON，前端直接按 JSON 渲染");
    }

    @Test
    void call_withEmptyInput_shouldNotThrow() {
        AiAgentService.AgentResult result = service.call("PRODUCT", "", 1000);
        assertNotNull(result);
        assertTrue(result.isSuccess());
    }

    @Test
    void call_allAgentTypes_shouldNeverFail() {
        String[] types = {"PRODUCT", "CONTENT", "VIDEO", "MARKETING", "DATA", "AFTERSALE", "UNKNOWN"};
        for (String type : types) {
            AiAgentService.AgentResult result = service.call(type, "测试 " + type, 1000);
            assertNotNull(result, "Agent " + type + " 不应返回null");
            assertTrue(result.isSuccess(), "Agent " + type + " 模拟模式应始终成功");
            assertTrue(result.getTokensUsed() > 0, "Agent " + type + " 应报告token消耗");
            assertNull(result.getError(), "Agent " + type + " 无错时应返回 null error");
        }
    }

    // ===== P1-9: 真实化改造(无 simulation fallback + OmniRoute priority-fallback) =====

    @Test
    void defaults_shouldPointToOmniroutePriorityFallback() {
        assertEquals("http://192.168.31.228:20128/v1/chat/completions",
                AiAgentService.DEFAULT_API_URL, "默认应接 OmniRoute 网关");
        assertEquals("priority-fallback", AiAgentService.DEFAULT_MODEL,
                "默认模型应为 OmniRoute priority-fallback combo");
    }

    @Test
    void call_withoutForceSimulate_onUnreachableGateway_returnsErrorNotSimulation() {
        // 不启用 forceSimulate,网关不可达(本测试环境大概率连不上,1s 超时)
        AiAgentService real = new AiAgentService(1);
        AiAgentService.AgentResult result = real.call("ORDER_PARSE", "张三 右275", 100);
        assertNotNull(result);
        if (!result.isSuccess()) {
            // 核心断言: 失败时必须返回 error,而不是 simulateResult 的 500-token 假成功
            assertNotNull(result.getError(), "真实化后失败必须带 error,禁止静默模拟");
            assertNull(result.getContent());
        } else {
            // 若测试环境恰好能连 OmniRoute,也允许成功(更理想)
            assertNotNull(result.getContent());
        }
        // 无论连通与否,都不能出现「失败却返回模拟特征值」
        if (!result.isSuccess()) {
            assertNotEquals(500L, result.getTokensUsed(), "失败时不应返回模拟的 500 tokens");
        }
    }

    @Test
    void extractContent_withReasoningContentFirst_skipsToMessageContent() throws Exception {
        // k3 ??????: reasoning_content ? message.content ??
        String body = "{\"choices\":[{\"message\":{\"role\":\"assistant\",\"content\":\"{\\\"a\\\":1}\",\"reasoning_content\":\"????...\"}}]}";
        AiAgentService svc = new AiAgentService(1);
        var m = AiAgentService.class.getDeclaredMethod("extractContent", String.class);
        m.setAccessible(true);
        String content = (String) m.invoke(svc, body);
        assertEquals("{\"a\":1}", content, "??? reasoning_content,?? message.content");
    }

    @Test
    void extractContent_withPlainOpenAiFormat_stillWorks() throws Exception {
        String body = "{\"choices\":[{\"message\":{\"content\":\"hello world\"}}],\"usage\":{\"total_tokens\":42}}";
        AiAgentService svc = new AiAgentService(1);
        var m = AiAgentService.class.getDeclaredMethod("extractContent", String.class);
        m.setAccessible(true);
        assertEquals("hello world", (String) m.invoke(svc, body));
    }
}
