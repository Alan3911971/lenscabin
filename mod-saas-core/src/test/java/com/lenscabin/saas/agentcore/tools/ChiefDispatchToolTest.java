package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentTool;
import com.lenscabin.saas.agentcore.AgentToolContext;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 总管家派单工具守卫。
 *
 * 守的是四件事，每一件都能把编排层变成事故放大镜：
 *   ① 只能派给存在的同事，且永不能派给自己（否则两个 BotBudget 套娃，成本不可控）；
 *   ② 子单数量与总墙钟有硬上限（setTimeout 是社会工程学，不是约束）；
 *   ③ 子单跑失败不许隐形（汇总里必须看得见是谁挂的、为什么挂）；
 *   ④ 回给模型的每一句话都来自真实执行结果，没有一句是工具自己的猜测。
 */
class ChiefDispatchToolTest {

    private static AgentToolContext ctx() {
        return new AgentToolContext(1L, 9L, "店长", null, 100L);
    }

    private static Map<String, Object> task(String agent, String goal) {
        Map<String, Object> m = new HashMap<>();
        m.put("agent", agent);
        m.put("goal", goal);
        return m;
    }

    private static Map<String, Object> args(Object tasks) {
        Map<String, Object> a = new HashMap<>();
        a.put("tasks", tasks);
        return a;
    }

    /** 桩 Runner：按预设返回，同时记录被派了谁 */
    private static class StubRunner implements ChiefDispatchTool.ChildRunner {
        final List<String> agents = new ArrayList<>();
        final List<String> goals = new ArrayList<>();
        long tokensPer = 100;
        long msPer = 1000;
        boolean delivered = true;
        boolean boom = false;
        String deliveryTool = "draft_order";

        @Override
        public ChiefDispatchTool.ChildResult run(AgentToolContext ctx, String agentCode, String goal) {
            agents.add(agentCode);
            goals.add(goal);
            if (boom) throw new IllegalStateException("子任务执行器炸了");
            ChiefDispatchTool.ChildResult r = new ChiefDispatchTool.ChildResult();
            r.taskId = 200L + agents.size();
            r.agentCode = agentCode;
            r.label = ChiefDispatchTool.labelOf(agentCode);
            r.status = "COMPLETED";
            r.answer = agentCode + " 的结论原文";
            r.tokens = tokensPer;
            r.elapsedMs = msPer;
            r.delivered = delivered;
            r.deliveryTool = deliveryTool;
            return r;
        }
    }

    private static ChiefDispatchTool toolWith(StubRunner runner) {
        ChiefDispatchTool t = new ChiefDispatchTool();
        t.setRunner(runner);
        return t;
    }

    // ── ① 准入：不许编同事、不许自我递归 ───────────────────────────────────

    @Test
    void 未知同事代号必须被拒并且列出可用名单() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        AgentTool.NonRetryable e = assertThrows(AgentTool.NonRetryable.class,
                () -> t.execute(args(Arrays.asList(task("SALES_NINJA", "看看销售"))), ctx()));
        assertTrue(e.getMessage().contains("不存在"), e.getMessage());
        assertTrue(e.getMessage().contains("MARKETING"), "拒绝理由里必须给可用名单，否则模型还得再猜一轮");
        assertEquals(0, r.agents.size(), "被拒绝的单不许跑到执行器里去");
    }

    @Test
    void 不许派给总管家自己() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        AgentTool.NonRetryable e = assertThrows(AgentTool.NonRetryable.class,
                () -> t.execute(args(Arrays.asList(task("CHIEF", "再拆一层"))), ctx()));
        assertTrue(e.getMessage().contains("总管家"), e.getMessage());
        assertEquals(0, r.agents.size());
    }

    @Test
    void 小写代号要认_模型经常不写大写() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        t.execute(args(Arrays.asList(task("data", "看近 30 天成交"))), ctx());
        assertEquals(Arrays.asList("DATA"), r.agents);
    }

    @Test
    void 缺目标的单子不许派出去() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        assertThrows(AgentTool.NonRetryable.class,
                () -> t.execute(args(Arrays.asList(task("DATA", "   "))), ctx()));
        assertEquals(0, r.agents.size());
    }

    // ── ② 有界：子单数量与总墙钟 ───────────────────────────────────────────

    @Test
    void 子任务数量超上限必须拒绝并说明上限() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < ChiefDispatchTool.MAX_SUBTASKS + 1; i++) {
            many.add(task("DATA", "第 " + i + " 件事"));
        }
        AgentTool.NonRetryable e = assertThrows(AgentTool.NonRetryable.class,
                () -> t.execute(args(many), ctx()));
        assertTrue(e.getMessage().contains(String.valueOf(ChiefDispatchTool.MAX_SUBTASKS)), e.getMessage());
        assertEquals(0, r.agents.size(), "超限时不许先跑前几个再报错");
    }

    @Test
    void 一模一样的单子只派一次() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(
                task("DATA", "看近 30 天成交"),
                task("DATA", "看近 30 天成交"))), ctx());
        assertEquals(1, r.agents.size(), "同一件事派两遍等于钱花两遍、结论撞车");
        assertTrue(out.contains("已派出 1 个"), out);
    }

    @Test
    void 超长目标要被截断而不是整条拒掉() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 100; i++) sb.append("帮我看看销售数据");
        t.execute(args(Arrays.asList(task("DATA", sb.toString()))), ctx());
        assertEquals(ChiefDispatchTool.GOAL_MAX_CHARS, r.goals.get(0).length());
    }

    // ── ③ 失败不隐形 ───────────────────────────────────────────────────────

    @Test
    void 执行器抛异常要变成明确的失败原因而不是吞掉() {
        StubRunner r = new StubRunner();
        r.boom = true;
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(task("DATA", "看数据"))), ctx());
        assertTrue(out.contains("FAILED"), out);
        assertTrue(out.contains("子任务执行器炸了"), "原因必须落到结论里，否则没人知道该查谁");
    }

    @Test
    void 单个子任务失败不影响其它子任务() {
        ChiefDispatchTool t = new ChiefDispatchTool();
        StubRunner ok = new StubRunner();
        t.setRunner((ctx, agentCode, goal) -> {
            if ("ORDER".equals(agentCode)) {
                return ChiefDispatchTool.ChildResult.fail("ORDER", "开单辅助", "查不到这个客户");
            }
            return ok.run(ctx, agentCode, goal);
        });
        String out = t.execute(args(Arrays.asList(
                task("ORDER", "给老客配第二副"), task("DATA", "看成交"))), ctx());
        assertTrue(out.contains("成功 1 / 失败 1"), out);
        assertTrue(out.contains("查不到这个客户"), out);
        assertTrue(out.contains("DATA 的结论原文"), "没挂的那个子任务结论必须照样带回来");
    }

    @Test
    void 子任务没给结论要说没给不许留白() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = new ChiefDispatchTool();
        t.setRunner((ctx, agentCode, goal) -> {
            ChiefDispatchTool.ChildResult c = r.run(ctx, agentCode, goal);
            c.answer = null;
            return c;
        });
        String out = t.execute(args(Arrays.asList(task("DATA", "看数据"))), ctx());
        assertTrue(out.contains("本次没有产出任何结论文本"), "空结论留白会被当成默认成功");
    }

    // ── ④ 事实来自执行侧 ───────────────────────────────────────────────────

    @Test
    void 汇总数字必须来自子任务真实返回值() {
        StubRunner r = new StubRunner();
        r.tokensPer = 4321;
        r.msPer = 12000;
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(
                task("DATA", "看成交"), task("GOODS", "看库存"))), ctx());
        assertTrue(out.contains("4321 token"), out);
        assertTrue(out.contains("12000ms"), out);
        assertTrue(out.contains("合计 8642 token"), "每个子任务 4321，两个就该是 8642 —— 不许估算");
        assertTrue(out.contains("24000ms"), out);
    }

    @Test
    void 没产出单据要明写_不许默认成功() {
        StubRunner r = new StubRunner();
        r.delivered = false;
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(task("ORDER", "开个单"))), ctx());
        assertTrue(out.contains("draft_order 本次未被调用"), out);
        assertTrue(out.contains("其中 0 个子任务产出了待审单据"), out);
    }

    @Test
    void 只读岗的交付字段要说清楚它本就不出单据() {
        StubRunner r = new StubRunner();
        r.deliveryTool = null;
        r.delivered = false;
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(task("DATA", "看成交"))), ctx());
        assertTrue(out.contains("本岗位只出结论，不产出单据"), out);
    }

    @Test
    void runner没装配时要明说没派出去() {
        ChiefDispatchTool t = new ChiefDispatchTool();
        AgentTool.NonRetryable e = assertThrows(AgentTool.NonRetryable.class,
                () -> t.execute(args(Arrays.asList(task("DATA", "看数据"))), ctx()));
        assertTrue(e.getMessage().contains("未能发出子任务"), e.getMessage());
    }

    // ── 参数解析容错 ───────────────────────────────────────────────────────

    @Test
    void 忘记包tasks时也要能派出去() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        Map<String, Object> single = new HashMap<>();
        single.put("agent", "DATA");
        single.put("goal", "看近 30 天成交");
        t.execute(single, ctx());
        assertEquals(Arrays.asList("DATA"), r.agents);
    }

    @Test
    void 空参数要被拒而不是空手成功() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        Map<String, Object> empty = new HashMap<>();
        assertThrows(AgentTool.NonRetryable.class, () -> t.execute(empty, ctx()));
        assertEquals(0, r.agents.size());
    }

    // ── 2026-11-01 生产实测：模型把 tasks 写成了空字符串，整轮白跑 ─────────────

    @Test
    void tasks写成空字符串必须明确拒绝() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        Map<String, Object> a = new HashMap<>();
        a.put("tasks", "");
        AgentTool.NonRetryable e = assertThrows(AgentTool.NonRetryable.class, () -> t.execute(a, ctx()));
        assertTrue(e.getMessage().contains("没有解析出任何子任务"), e.getMessage());
        assertEquals(0, r.agents.size());
    }

    /**
     * 报错里必须给「照抄即可」的模板。
     * 只描述格式的报错对模型没用：它不知道该把自己写的那段换成什么，于是原样重试
     * （2026-11-02 生产 trace：连续 3 轮 {"tasks":""}，53 秒烧完什么都没派出去）。
     */
    @Test
    void 报错必须带可照抄的模板而不是只描述格式() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        Map<String, Object> a = new HashMap<>();
        a.put("tasks", "");
        AgentTool.NonRetryable e = assertThrows(AgentTool.NonRetryable.class, () -> t.execute(a, ctx()));
        String m = e.getMessage();
        assertTrue(m.contains("你这次传的是"), "要把它自己传的东西回显出来，它才知道错在哪");
        assertTrue(m.contains("{\"tasks\":[{\"agent\""), "必须给出可整段照抄的数组写法");
        assertTrue(m.contains("DATA:"), "必须给出可整段照抄的一行文本写法");
        assertTrue(m.contains("直接 FINAL"), "分不出子任务时要给一条体面的退路，否则它只能硬重试");
    }

    // ── 2026-11-02 生产实证：模型写不出嵌套 JSON 数组，得给它一条写得出的路 ──────────

    @Test
    void tasks写成一行文本也要能派出去() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args("DATA: 看近 30 天成交单数与客单价; MARKETING: 出一份老客邀约方案"), ctx());
        assertEquals(Arrays.asList("DATA", "MARKETING"), r.agents);
        assertEquals("看近 30 天成交单数与客单价", r.goals.get(0));
        assertEquals("出一份老客邀约方案", r.goals.get(1));
        assertTrue(out.contains("已派出 2 个"), out);
    }

    @Test
    void 一行文本认中文冒号和换行分隔() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        t.execute(args("DATA：看成交\nTECH：查数据缺口"), ctx());
        assertEquals(Arrays.asList("DATA", "TECH"), r.agents);
    }

    @Test
    void 一行文本里认不出的代号不许乱派() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        // 「小张」不是任何 Bot —— 认不出就跳过，不许拿它当代号去派
        t.execute(args("小张: 去把货盘一下; DATA: 看成交"), ctx());
        assertEquals(Arrays.asList("DATA"), r.agents, "认不出的代号必须整段丢弃，不能派给陌生人");
    }

    @Test
    void 一行文本全是认不出的代号时按没派出处理() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        assertThrows(AgentTool.NonRetryable.class,
                () -> t.execute(args("看看最近生意怎么样吧"), ctx()));
        assertEquals(0, r.agents.size(), "一句没有代号的话不许被拆成莫名其妙的子任务");
    }

    @Test
    void tasks写成JSON字符串也要能派出去() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        Map<String, Object> a = new HashMap<>();
        a.put("tasks", "[{\"agent\":\"DATA\",\"goal\":\"看近 30 天成交\"}]");
        String out = t.execute(a, ctx());
        assertEquals(Arrays.asList("DATA"), r.agents, "模型把数组写成 JSON 字符串是常态，直接判格式错误会白烧一轮");
        assertTrue(out.contains("已派出 1 个"), out);
    }

    @Test
    void 汇总段必须写明纪律_不许补充工具没返回的数字() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(task("DATA", "看成交"))), ctx());
        assertTrue(out.contains("不得补充任何工具没返回的数字"), out);
        assertTrue(out.contains("未派出"), "即使没跳过任何子任务，纪律里也要提前堵住「把未派出写成已派出」");
    }

    @Test
    void 汇总必须排在明细之前() {
        StubRunner r = new StubRunner();
        ChiefDispatchTool t = toolWith(r);
        String out = t.execute(args(Arrays.asList(
                task("DATA", "看成交"), task("GOODS", "看库存"))), ctx());
        int s = out.indexOf("【派单结果】");
        int d = out.indexOf("子任务 1");
        assertTrue(s >= 0, out);
        assertTrue(d > s, "引擎会把工具返回截断到 2000 字，明细在前面的话，"
                + "被切掉的刚好是「成功几个 / 失败几个」这一句");
    }

    @Test
    void 工具不是危险工具且名字固定() {
        ChiefDispatchTool t = new ChiefDispatchTool();
        assertFalse(t.dangerous(), "派单只是把活分下去，单据仍要店长审核，不该进人工确认闸门");
        assertEquals("delegate_to_bots", t.name());
        assertTrue(t.argsExample().contains("tasks"));
        assertNull(t.confirmText(new HashMap<>()));
    }
}
