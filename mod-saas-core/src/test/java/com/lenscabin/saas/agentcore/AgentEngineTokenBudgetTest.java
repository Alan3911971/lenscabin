package com.lenscabin.saas.agentcore;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.saas.service.ModelRouterService;
import com.lenscabin.saas.service.ModelRouterService.ChatResult;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 「熔断 token 预算与真实计费同源」守卫。
 *
 * <p>缺陷定因：旧 {@code AgentEngine.run()} 用 {@code Math.max(1, reply.length() / 4)}
 * 扣预算，只算了模型输出字符；真实扣费取网关 usage 的
 * prompt_tokens + completion_tokens + reasoning_tokens（{@code ModelRouterService} 里写进
 * QuotaConsumption.modelTokens / AiCallLog.cost 的 actualTokens）。生产实测两者差 13.6 倍与
 * 80 倍，于是 30000 的 token 熔断形同虚设，AgentTrace.totalTokens 是假值，进而写进
 * lc_agent_task.tokens_used、展示给店长。真实扣费与流水本身没错，本组用例只锁「同源」。</p>
 *
 * <p>测试手法：{@link StubRouter} 只替换 {@code doChatCompletion}（那段要连库/连网关的
 * 计费主逻辑），{@code chatCompletion} / {@code chatCompletionDetailed} 两个 public 入口
 * 仍走真实代码。这样纯 JUnit 不启 Spring 上下文、不引新依赖，也能覆盖老签名回归。</p>
 */
class AgentEngineTokenBudgetTest {

    // ── 桩 ────────────────────────────────────────────────────────────────
    private static class StubRouter extends ModelRouterService {
        final List<ChatResult> scripted = new ArrayList<>();
        RuntimeException failure = null;
        boolean fallbackMode = false;
        int calls = 0;
        Long lastRefId = null;
        boolean refIdRecorded = false;
        int lastMaxTokens = -1;
        long lastTokens = -1L;

        StubRouter() {
            super(null, null, null, null, null);
        }

        StubRouter then(ChatResult result) {
            scripted.add(result);
            return this;
        }

        StubRouter failWith(RuntimeException ex) {
            this.failure = ex;
            return this;
        }

        /** 模拟「网关没返回 usage」：按与扣费同源的字符估算构造结果 */
        StubRouter fallback() {
            this.fallbackMode = true;
            return this;
        }

        @Override
        protected ChatResult doChatCompletion(Long storeId, String agentType, String systemPrompt,
                                              String userInput, List<ChatMessage> history,
                                              int maxTokens, Long refId) {
            calls++;
            lastRefId = refId;
            refIdRecorded = true;
            lastMaxTokens = maxTokens;
            if (failure != null) {
                throw failure;
            }
            ChatResult r;
            if (fallbackMode) {
                String text = "FINAL: 估算路径正常";
                r = new ChatResult(text, resolveActualTokens(null, text, userInput, systemPrompt));
            } else if (scripted.isEmpty()) {
                r = new ChatResult("FINAL: 桩默认回复", 1L);
            } else {
                r = scripted.get(Math.min(calls - 1, scripted.size() - 1));
            }
            lastTokens = r.tokens();
            return r;
        }
    }

    private static AgentEngine.RunRequest req(AgentBudget budget) {
        AgentEngine.RunRequest r = new AgentEngine.RunRequest();
        r.storeId = 1L;
        r.userId = 2L;
        r.username = "tester";
        r.agentType = "UNIT_TEST";
        r.goal = "做个系统体检";
        r.tools = new ArrayList<>();   // 空工具列表：第 1 轮 FINAL 不被「不许空手交卷」护栏驳回
        r.budget = budget;
        r.taskId = 99L;
        return r;
    }

    // ── ① 有 usage：输出很短但 usage 很大，旧逻辑漏熔断，新逻辑必须触发 ──────

    @Test
    void 有usage时_按真实token触发熔断_旧字符估算会漏熔断() {
        String shortReply = "FINAL: 本店一切正常";
        long realUsage = 3079L;                       // 生产 A1 实测：记 227 / 实 3079
        long legacyEstimate = Math.max(1L, shortReply.length() / 4L);
        AgentBudget budget = new AgentBudget(8, 120_000L, 100L);
        StubRouter stub = new StubRouter().then(new ChatResult(shortReply, realUsage));

        AgentResult r = new AgentEngine(stub).run(req(budget));

        assertTrue(legacyEstimate < 100L,
                "前置条件：旧口径只按输出字符数估算，远小于 100 预算，旧逻辑根本不会熔断");
        assertEquals(AgentResult.Status.BUDGET_EXCEEDED, r.status);
        assertEquals("BUDGET", r.trace.stopReason);
        assertEquals(realUsage, budget.usedTokens(), "budget 必须按真实 usage 扣，不是按输出字符数");
        assertEquals(realUsage, r.trace.totalTokens, "落库的 totalTokens 必须同源");
        assertEquals(realUsage, r.trace.steps.get(0).tokens, "单步 tokens 必须同源");
        assertEquals(1, stub.calls, "熔断发生在第 1 轮 charge，不应再发起第 2 次模型调用");
        assertTrue(r.errorMsg != null && r.errorMsg.contains("token 预算耗尽"),
                "熔断信息要能说清是 token 预算耗尽，实际: " + r.errorMsg);
    }

    @Test
    void 有usage但未超预算_trace与budget都记真实值_不退回字符估算() {
        String shortReply = "FINAL: 体检完成";
        long realUsage = 2084L;                       // 生产 D2 实测：记 26 / 实 2084
        AgentBudget budget = new AgentBudget(8, 120_000L, 30_000L);
        StubRouter stub = new StubRouter().then(new ChatResult(shortReply, realUsage));

        AgentResult r = new AgentEngine(stub).run(req(budget));

        assertEquals(AgentResult.Status.SUCCESS, r.status);
        assertEquals("FINAL", r.trace.stopReason);
        assertEquals(realUsage, budget.usedTokens());
        assertEquals(realUsage, r.trace.totalTokens);
        assertEquals(realUsage, r.trace.steps.get(0).tokens);
        assertNotEquals(Math.max(1L, shortReply.length() / 4L), r.trace.totalTokens,
                "绝不能退回按输出字符数估算");
        assertTrue(r.answer != null && r.answer.contains("体检完成"), "回复文本必须原样保留");
    }

    // ── ② usage 为 null：回退估算且不崩 ────────────────────────────────────

    @Test
    void usage为null_回退到与计费同源的字符估算() {
        String content = "abcd";        // 4
        String user = "12345678";     // 8
        String system = "xyz";        // 3
        long expected = Math.max(1L, (4 + 8 + 3) / 4L);

        assertEquals(expected, ModelRouterService.resolveActualTokens(null, content, user, system));
        assertEquals(1L, ModelRouterService.resolveActualTokens(null, "", "", ""),
                "空串至少记 1 token，不许记 0 / 负数");
        assertEquals(1L, ModelRouterService.resolveActualTokens(null, null, null, null),
                "全 null 也不许抛异常");
        assertEquals(3079L, ModelRouterService.resolveActualTokens(3079L, "x".repeat(10000), "", ""),
                "有 usage 时完全以 usage 为准，正文再长也不参与估算");
        assertEquals(1L, ModelRouterService.resolveActualTokens(1L, "", "", ""),
                "usage 为 1 时也照原值返回，不被估算覆盖");
    }

    @Test
    void usage为null_引擎按回退值扣预算且任务不崩() {
        AgentBudget budget = new AgentBudget(8, 120_000L, 30_000L);
        StubRouter stub = new StubRouter().fallback();

        AgentResult r = new AgentEngine(stub).run(req(budget));

        assertEquals(AgentResult.Status.SUCCESS, r.status, "usage 缺失不许把任务搞崩");
        assertTrue(stub.lastTokens >= 1L, "回退估算至少 1 token");
        assertEquals(stub.lastTokens, budget.usedTokens());
        assertEquals(stub.lastTokens, r.trace.totalTokens);
        assertEquals(stub.lastTokens, r.trace.steps.get(0).tokens);
        assertEquals("估算路径正常", r.answer.trim(), "回复文本不受回退逻辑影响");
    }

    // ── ③ 第三方调用 chatCompletion 老签名：签名与返回内容不变 ───────────────

    @Test
    void 老签名chatCompletion_返回内容与refId透传不变() throws Exception {
        ChatResult canned = new ChatResult("第三方原文：模型回复", 3079L);
        StubRouter stub = new StubRouter().then(canned);

        // 6 参重载：mod-merchant / mod-ai-agent / 多模态空图分支在用
        String via6 = stub.chatCompletion(1L, "WECHAT_MARKETING", "sys", "user", null, 512);
        assertEquals("第三方原文：模型回复", via6);
        assertTrue(stub.refIdRecorded);
        assertNull(stub.lastRefId, "6 参重载必须继续透传 refId=null");
        assertEquals(512, stub.lastMaxTokens);

        // 7 参重载：AgentEngine 原先用它，refId 用于流水归因
        String via7 = stub.chatCompletion(1L, "DATA", "sys", "user", null, 512, 777L);
        assertEquals("第三方原文：模型回复", via7);
        assertEquals(Long.valueOf(777L), stub.lastRefId);

        // 新入口：同一个 doChatCompletion，文本一致、token 是真实计费值
        ChatResult detailed = stub.chatCompletionDetailed(1L, "DATA", "sys", "user", null, 512, 888L);
        assertEquals("第三方原文：模型回复", detailed.content());
        assertEquals(3079L, detailed.tokens());
        assertEquals(Long.valueOf(888L), stub.lastRefId);
        assertEquals(via6, detailed.content(), "新旧入口拿到的必须是同一份文本");
        assertEquals(3, stub.calls, "每个入口各调用一次主逻辑，不重复扣费");

        // 反射再确认两个老签名仍是 String 返回（防止有人顺手改成 ChatResult）
        assertSame(String.class, ModelRouterService.class.getMethod("chatCompletion",
                Long.class, String.class, String.class, String.class, List.class, int.class)
                .getReturnType());
        assertSame(String.class, ModelRouterService.class.getMethod("chatCompletion",
                Long.class, String.class, String.class, String.class, List.class, int.class, Long.class)
                .getReturnType());
    }

    // ── ④ 失败 / 额度不足：不给 budget 记假账 ───────────────────────────────

    @Test
    void 额度不足时_不给budget记假账_异常信息保留() {
        AgentBudget budget = new AgentBudget(8, 120_000L, 30_000L);
        StubRouter stub = new StubRouter().failWith(
                new ModelRouterService.QuotaInsufficientException("模型额度不足，当前剩余: 0 token，需要: 1800"));

        AgentResult r = new AgentEngine(stub).run(req(budget));

        assertEquals(AgentResult.Status.ERROR, r.status);
        assertEquals("ERROR", r.trace.stopReason);
        assertTrue(r.errorMsg != null && r.errorMsg.contains("额度不足"),
                "额度不足文案必须原样透出，实际: " + r.errorMsg);
        assertEquals(0L, budget.usedTokens(), "没拿到模型结果，一分钱 token 都不许记进预算");
        assertEquals(0L, r.trace.totalTokens);
        assertEquals(0L, r.trace.steps.get(0).tokens, "没拿到模型结果就不许往 step 里写 token");
        assertEquals(1, stub.calls);
    }

    @Test
    void 模型调用失败时_同样不给budget记假账() {
        AgentBudget budget = new AgentBudget(8, 120_000L, 30_000L);
        StubRouter stub = new StubRouter().failWith(
                new ModelRouterService.ModelCallException("模型调用失败: 网关 502"));

        AgentResult r = new AgentEngine(stub).run(req(budget));

        assertEquals(AgentResult.Status.ERROR, r.status);
        assertEquals("ERROR", r.trace.stopReason);
        assertTrue(r.errorMsg != null && r.errorMsg.contains("502"));
        assertEquals(0L, budget.usedTokens());
        assertEquals(0L, r.trace.totalTokens);
        assertEquals(0L, r.trace.steps.get(0).tokens);
    }

    @Test
    void callModel_额度不足异常原样冒泡_不吞不改写() throws Exception {
        StubRouter stub = new StubRouter().failWith(
                new ModelRouterService.QuotaInsufficientException("模型额度不足，当前剩余: 0 token，需要: 1800"));
        AgentEngine engine = new AgentEngine(stub);
        Method m = AgentEngine.class.getDeclaredMethod("callModel", Long.class, String.class,
                String.class, String.class, List.class, Long.class);
        m.setAccessible(true);

        InvocationTargetException wrapper = assertThrows(InvocationTargetException.class,
                () -> m.invoke(engine, 1L, "UNIT_TEST", "sys", "user",
                        new ArrayList<ModelRouterService.ChatMessage>(), 99L));

        assertTrue(wrapper.getCause() instanceof ModelRouterService.QuotaInsufficientException,
                "线程池 ExecutionException 解包后必须是原异常类型，实际: " + wrapper.getCause());
        assertEquals("模型额度不足，当前剩余: 0 token，需要: 1800", wrapper.getCause().getMessage());
    }

    // ── 结果对象本身：文本与 token 互不串用 ─────────────────────────────────

    @Test
    void chatResult_文本与token互不串用() {
        ChatResult cr = new ChatResult("FINAL: ok", 3079L);
        assertEquals("FINAL: ok", cr.content());
        assertEquals(3079L, cr.tokens());
        assertNotEquals(Math.max(1L, cr.content().length() / 4L), cr.tokens(),
                "tokens 不是从 content 长度推出来的");
        ChatResult noContent = new ChatResult(null, 0L);
        assertNull(noContent.content());
        assertEquals(0L, noContent.tokens());
    }

    // ── 附：网关 usage 的口径（prompt + completion + reasoning）─────────────
    // 反射测 private 方法：不改生产可见性。这条锁定「真实 usage」的定义，
    // 正是 13.6 倍 / 80 倍差距的来源（reasoning_tokens + prompt_tokens 被旧估算漏掉）。
    @Test
    void 网关usage提取_prompt加completion加reasoning才等于真实计费() throws Exception {
        ObjectMapper om = new ObjectMapper();
        Method m = ModelRouterService.class.getDeclaredMethod("extractUsageTokens", JsonNode.class);
        m.setAccessible(true);
        ModelRouterService svc = new StubRouter();

        Long full = (Long) m.invoke(svc, om.readTree(
                "{\"usage\":{\"prompt_tokens\":2000,\"completion_tokens\":79,\"reasoning_tokens\":1000}}"));
        assertEquals(3079L, full.longValue(), "prompt+completion+reasoning 才是真实 usage（A1 实测 3079）");

        assertNull(m.invoke(svc, om.readTree("{\"choices\":[]}")),
                "上游没给 usage 必须返回 null，交给 resolveActualTokens 回退估算");
        assertNull(m.invoke(svc, om.readTree("{\"usage\":{\"prompt_tokens\":0,\"completion_tokens\":0}}")),
                "usage 全 0 视为无效，返回 null 而不是把 0 当真实用量");
    }
}
