package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentToolContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 开单查询的输出形状守卫。
 *
 * 2026-11-01 生产实测踩到的坑（坑 #162 的第二次发作，这次披着"输出啰嗦"的外衣）：
 * 判空用的是 nvl()，而 nvl() 是显示辅助 —— 它把 null 显示成「—」。
 * 于是 isEmpty() 永远为假，一条验光记录都没有的单子照样吐出
 * 「验光：R — / — × — / L — / — × — PD —」，7 单就是 7 行纯噪声。
 *
 * 后果不只是难看：上下文被撑大后第二轮生成超时 70 秒被熔断，任务直接 FAILED。
 * 更隐蔽的是，模型会把满屏「—」当成"有数据但为空"，进而沿用没有的旧度数。
 */
class OrderQueryOutputTest {

    /** 按页码喂结果的假 jdbc，同时记录 SQL 与入参 */
    static class StubJdbc extends JdbcTemplate {
        final List<List<Map<String, Object>>> pages = new ArrayList<>();
        final List<String> sqls = new ArrayList<>();
        final List<Object[]> args = new ArrayList<>();
        int idx = 0;

        @Override
        public List<Map<String, Object>> queryForList(String sql, Object... a) {
            sqls.add(sql);
            args.add(a == null ? new Object[0] : a);
            return idx < pages.size() ? pages.get(idx++) : new ArrayList<>();
        }
    }

    private static Map<String, Object> row(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i < kv.length; i += 2) {
            m.put(String.valueOf(kv[i]), kv[i + 1]);
        }
        return m;
    }

    /** 一条完全没有验光记录的配镜单：所有度数字段都是 null */
    private static Map<String, Object> orderWithoutRx() {
        return row("order_no", "SO-1", "status", "PAID",
                "total_amount", 656, "actual_pay_amount", 656,
                "frame_name", "商务钛金方形眼镜", "lens_name", "1.74超薄近视镜片",
                "left_sph", null, "left_cyl", null, "left_axis", null, "left_pd", null,
                "right_sph", null, "right_cyl", null, "right_axis", null, "right_pd", null,
                "d", "2026-09-02", "days", 60);
    }

    private static Map<String, Object> memberRow() {
        return row("id", 7L, "name", "客户甲", "phone", "13800138003",
                "member_level", null, "points", null, "last_visit_at", null, "tags", null);
    }

    private static StubJdbc jdbcWith(List<Map<String, Object>> history) {
        StubJdbc jdbc = new StubJdbc();
        jdbc.pages.add(new ArrayList<>(Collections.singletonList(memberRow())));
        jdbc.pages.add(history);
        return jdbc;
    }

    private static AgentToolContext ctx(StubJdbc jdbc) {
        return new AgentToolContext(1L, 1L, "tester", jdbc, 1L);
    }

    // ── 1. 没有度数就不要编出一行验光 ──────────────────────────────────────

    @Test
    void 没有验光记录的单子不准输出验光行() throws Exception {
        StubJdbc jdbc = jdbcWith(new ArrayList<>(Collections.singletonList(orderWithoutRx())));
        String out = new OrderQueryTool().execute(
                row("mode", "member", "keyword", "客户甲"), ctx(jdbc));

        assertFalse(out.contains("验光："), "一条度数都没有还输出了验光行：\n" + out);
        assertFalse(out.contains("— / —"), "输出里仍有满屏破折号：\n" + out);
        assertFalse(out.contains("PD —"), "SQL 里没取瞳距却打印了 PD —：\n" + out);
        // 取而代之的是一句人能读懂、且能指导动作的汇总
        assertTrue(out.contains("没有记录验光度数"),
                "没度数时必须汇总提示，且必须说清要重新验光：\n" + out);
        assertTrue(out.contains("重新验光"), out);
    }

    @Test
    void 有度数的单子要照常输出验光() throws Exception {
        Map<String, Object> o = orderWithoutRx();
        o.put("left_sph", "-3.25");
        o.put("left_cyl", "-0.75");
        o.put("left_axis", 170);
        o.put("left_pd", 64);

        StubJdbc jdbc = jdbcWith(new ArrayList<>(Collections.singletonList(o)));
        String out = new OrderQueryTool().execute(
                row("mode", "member", "keyword", "客户甲"), ctx(jdbc));

        assertTrue(out.contains("验光："), "有度数却不输出验光行：\n" + out);
        assertTrue(out.contains("-3.25"), out);
        assertTrue(out.contains("PD 64"), out);
        assertFalse(out.contains("没有记录验光度数"), out);
    }

    @Test
    void 部分单有度数时只给有度数的那几单打验光行() throws Exception {
        Map<String, Object> withRx = orderWithoutRx();
        withRx.put("right_sph", "-2.00");
        withRx.put("right_cyl", "-0.50");
        withRx.put("right_axis", 180);

        List<Map<String, Object>> history = new ArrayList<>();
        history.add(orderWithoutRx());   // 无度数
        history.add(withRx);             // 有度数

        StubJdbc jdbc = jdbcWith(history);
        String out = new OrderQueryTool().execute(
                row("mode", "member", "keyword", "客户甲"), ctx(jdbc));

        // 只该出现 1 行验光，且不该再兜那句"全部没度数"
        int n = out.split("验光：", -1).length - 1;
        assertEquals(1, n, "验光行数量不对：\n" + out);
        assertFalse(out.contains("没有记录验光度数"), out);
    }

    // ── 2. 历史条数要有上限：上下文撑大会让下一轮生成超时 ─────────────────

    @Test
    void 历史配镜最多只取5单_哪怕模型要10单() throws Exception {
        List<Map<String, Object>> many = new ArrayList<>();
        for (int i = 0; i < 12; i++) {
            Map<String, Object> o = orderWithoutRx();
            o.put("order_no", "SO-" + i);
            many.add(o);
        }
        StubJdbc jdbc = jdbcWith(many);
        new OrderQueryTool().execute(
                row("mode", "member", "keyword", "客户甲", "limit", 10), ctx(jdbc));

        // 历史查询是第 2 条 SQL，入参顺序 = (storeId, memberId, limit)
        Object[] historyArgs = jdbc.args.get(1);
        assertEquals(5, historyArgs[historyArgs.length - 1],
                "历史 LIMIT 没有压到 5，上下文会被撑爆：limit 实参="
                        + historyArgs[historyArgs.length - 1]);
        assertTrue(jdbc.sqls.get(1).contains("lc_spectacle_order"), jdbc.sqls.get(1));
    }
}
