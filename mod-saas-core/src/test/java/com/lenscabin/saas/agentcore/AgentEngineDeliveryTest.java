package com.lenscabin.saas.agentcore;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 引擎「交付完整性」判定守卫。
 *
 * 这两条红线都是 2026-11-01 在生产上真踩出来的，不是设计推演：
 *
 * 1. 收尾催办从第 2 轮起一刀切地禁掉所有工具，而开单岗的流程是「查 → 建档 → 汇报」，
 *    于是 draft_order 永远被挡在门外。模型为了交差，干脆在 FINAL 里写
 *    「草稿需店长审核后才会转成正式单」，而 ai_sales_agent_order_draft 是 0 行。
 *    ⇒ 卡片显示「累计任务 7 / 累计草稿 0」，看着在干活，其实一件单据都没建。
 *
 * 2. 判断「活干完没有」如果采信模型自述，就会读到它编的那句话。
 *    ⇒ 必须按「建档工具是否被真实调用过」判定，与答案文字无关。
 */
class AgentEngineDeliveryTest {

    // ── 假工具 ─────────────────────────────────────────────────────────────
    private static AgentTool tool(final String name) {
        return new AgentTool() {
            @Override public String name() { return name; }
            @Override public String description() { return "测试用"; }
            @Override public String argsExample() { return "{}"; }
            @Override public boolean dangerous() { return false; }
            @Override public String execute(Map<String, Object> args, AgentToolContext ctx) { return "ok"; }
        };
    }

    private static AgentEngine.RunRequest req(String... toolNames) {
        AgentEngine.RunRequest r = new AgentEngine.RunRequest();
        r.tools = new ArrayList<>();
        for (String n : toolNames) {
            r.tools.add(tool(n));
        }
        return r;
    }

    private static Set<String> called(String... names) {
        return new HashSet<>(Arrays.asList(names));
    }

    // ── 1. 哪个工具才算「交付动作」────────────────────────────────────────

    @Test
    void draftToolOf_开单岗_认的是建档工具不是查询工具() {
        assertEquals("draft_order",
                AgentEngine.draftToolOf(req("query_order_info", "draft_order")));
    }

    @Test
    void draftToolOf_只有只读工具时不产出单据() {
        // DATA / TECH 就是这种：它们的产出是分析结论，本来就不该硬造一张草稿
        assertNull(AgentEngine.draftToolOf(req("query_sales", "query_member")));
    }

    @Test
    void draftToolOf_没有工具也不炸() {
        assertNull(AgentEngine.draftToolOf(req()));
    }

    // ── 2. 收尾催办不许把交付动作一起禁掉（本次的核心坑）──────────────────

    @Test
    void undoneDeliveryTool_查完还没建档_必须催它建档而不是催它收尾() {
        // 这一条如果退化成返回 null，引擎就会注入「只允许输出 FINAL，再调工具视为失败」，
        // 建档动作当场被禁 —— 5 个岗位因此全部只在说话、不落单据。
        assertEquals("draft_order",
                AgentEngine.undoneDeliveryTool(req("query_order_info", "draft_order"),
                        called("query_order_info")));
    }

    @Test
    void undoneDeliveryTool_建档已完成_才允许收尾() {
        assertNull(AgentEngine.undoneDeliveryTool(req("query_order_info", "draft_order"),
                called("query_order_info", "draft_order")));
    }

    @Test
    void undoneDeliveryTool_只读岗位不受交付约束() {
        // 否则会逼着 SERVICE 在没有售后单时也造一张退款草稿
        assertNull(AgentEngine.undoneDeliveryTool(req("query_service"), called("query_service")));
    }

    // ── 3. 结论里的交付说明必须按事实算，不采信模型自述 ───────────────────

    @Test
    void deliveryNote_没调建档工具_结论必须自己承认没建档() {
        String note = AgentEngine.deliveryNote(req("query_order_info", "draft_order"),
                called("query_order_info"),
                called("query_order_info"), 2);
        assertTrue(note.contains("没有生成任何草稿"), note);
        assertTrue(note.contains("draft_order"), note);
        // 必须说清这不是单据，防止店长拿它当草稿去找
        assertTrue(note.contains("不是已建档的单据"), note);
    }

    @Test
    void deliveryNote_建档过_就报已生成并说明还要人工审核() {
        String note = AgentEngine.deliveryNote(req("query_order_info", "draft_order"),
                called("query_order_info", "draft_order"),
                called("query_order_info", "draft_order"), 3);
        assertTrue(note.contains("已生成 1 条草稿"), note);
        assertTrue(note.contains("待审"), note);
        assertFalse(note.contains("没有生成"), note);
    }

    @Test
    void deliveryNote_只读岗位结论后面不追加交付说明() {
        assertEquals("", AgentEngine.deliveryNote(req("query_sales"), called("query_sales"), called("query_sales"), 3));
    }

    /**
     * 反例守卫：绝不能靠扫答案文字判断有没有建档。
     * 模型在草稿表 0 行的情况下写出过「草稿需店长审核后才会转成正式单」——
     * 任何"看答案里有没有提到草稿"的实现都会在这里被抓住。
     */
    @Test
    void deliveryNote_模型自称已建档但没调用工具_仍然判定为没建档() {
        String modelAnswer = "草稿 #1 已生成，需店长审核后才会转成正式单。";
        assertTrue(modelAnswer.contains("草稿"));
        String note = AgentEngine.deliveryNote(req("query_order_info", "draft_order"),
                called("query_order_info"),
                called("query_order_info"), 4);
        assertTrue(note.contains("没有生成任何草稿"), note);
    }

    /**
     * 2026-11-01 生产实测的第三类骗术：工具**被点了名**，但参数写错、调用跑错退出。
     *
     * 当时总管家把 tasks 写成空字符串，delegate_to_bots 抛不可重试错误、一个子任务没派出，
     * 结论末尾却拼上「子任务已按台账真实派出」—— 因为判定只看「工具有没有被调用」，
     * 不看成没成。把「点名了」当成「办成了」，和之前读答案文字判断产出是同一个错误。
     */
    @Test
    void deliveryNote_调用报错的工具不算交付过() {
        Set<String> tried = called("draft_order");
        Set<String> ok = called("query_order_info");
        String note = AgentEngine.deliveryNote(req("query_order_info", "draft_order"), tried, ok, 2);
        assertTrue(note.contains("没有生成任何草稿"), note);
        assertTrue(note.contains("上一次调用报错退出"), "必须写明是报错退出，不许写成已生成");
        assertFalse(note.contains("已生成 1 条草稿"), note);
    }

    @Test
    void undoneDeliveryTool_调用报错过_仍然要催它重做() {
        // 否则这一趟就永久停在「它说它做了」的假象上，再没有第二次机会
        assertEquals("draft_order",
                AgentEngine.undoneDeliveryTool(req("query_order_info", "draft_order"),
                        called("query_order_info")));
    }

    // ── 4. 落在 AgentResult 上的那个布尔值也必须同一口径 ──────────────────

    @Test
    void hasDelivered_只看成功返回的调用() {
        assertFalse(AgentEngine.hasDelivered("draft_order", called("query_order_info")));
        assertFalse(AgentEngine.hasDelivered("draft_order", called()));
        assertFalse(AgentEngine.hasDelivered(null, called("draft_order")), "只读岗位没有交付动作");
        assertTrue(AgentEngine.hasDelivered("draft_order", called("draft_order")));
        assertTrue(AgentEngine.hasDelivered("delegate_to_bots", called("delegate_to_bots")));
    }

    @Test
    void deliveryNote_总管家调用失败不许说已派出() {
        Set<String> tried = called("delegate_to_bots");
        Set<String> ok = called();
        String note = AgentEngine.deliveryNote(req("delegate_to_bots"), tried, ok, 2);
        assertTrue(note.contains("本次没有派出任何子任务"), note);
        assertFalse(note.contains("已按下面的派单台账真实派出"), note);
    }
}
