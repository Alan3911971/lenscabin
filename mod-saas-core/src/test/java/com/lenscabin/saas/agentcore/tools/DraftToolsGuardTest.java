package com.lenscabin.saas.agentcore.tools;

import com.lenscabin.saas.agentcore.AgentToolContext;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

/**
 * 三个「写草稿」工具的闸门测试。
 *
 * 为什么单独测这三个：它们是把钱和库存写进系统的唯一入口。
 * 草稿本身有 draft_status=PENDING 兜底（不审不生效），
 * 所以真正的风险不是"误写"，而是"写进去一条算错金额/缺字段的单"，
 * 审核的人看一眼觉得没问题就放行了 —— 那时候闸门已经失效。
 *
 * 这里用一个记录型 JdbcTemplate 而不是 Mockito：
 * 我们关心的是「传进 SQL 的参数对不对」，
 * 而 update(String, Object...) 是变参，Mockito 捕获变参很别扭。
 */
class DraftToolsGuardTest {

    /** 只记录入参、不做任何真实写入 */
    static class RecordingJdbc extends JdbcTemplate {
        final List<Object[]> calls = new ArrayList<>();
        final List<String> sqls = new ArrayList<>();

        @Override
        public int update(String sql, Object... args) {
            sqls.add(sql);
            calls.add(args == null ? new Object[0] : args);
            return 1;
        }

        @Override
        @SuppressWarnings("unchecked")
        public <T> T queryForObject(String sql, Class<T> requiredType) {
            return (T) Long.valueOf(1001L);
        }

        @Override
        public List<Map<String, Object>> queryForList(String sql, Object... args) {
            // 查询也要记录：只读工具「查了几次、传了什么参数」同样是契约的一部分
            sqls.add(sql);
            calls.add(args == null ? new Object[0] : args);
            return new ArrayList<>();
        }
    }

    private AgentToolContext ctx(RecordingJdbc jdbc) {
        return new AgentToolContext(1L, 7L, "tester", jdbc, 55L);
    }

    private static Map<String, Object> args(Object... kv) {
        Map<String, Object> m = new LinkedHashMap<>();
        for (int i = 0; i + 1 < kv.length; i += 2) m.put(String.valueOf(kv[i]), kv[i + 1]);
        return m;
    }

    private static BigDecimal bd(Object[] a, int i) {
        return new BigDecimal(String.valueOf(a[i]));
    }

    // ══════════ 开单草稿 ══════════

    @Test
    void draftOrder_missingCustomer_shouldRefuseAndNotWrite() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftOrderTool().execute(
                args("frameName", "钛架", "framePrice", 680, "recommendReason", "上次配镜已满两年，建议更换"),
                ctx(jdbc));
        assertTrue(out.contains("✗"), out);
        assertTrue(out.contains("customerName 为空"), out);
        assertTrue(jdbc.calls.isEmpty(), "校验不通过时绝不能写库");
    }

    @Test
    void draftOrder_discountExceedsGoods_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftOrderTool().execute(
                args("customerName", "张伟", "customerPhone", "13800138000",
                        "frameName", "钛架", "framePrice", 300,
                        "discountAmount", 500, "discountReason", "老客",
                        "recommendReason", "上次配镜已满两年，建议更换"),
                ctx(jdbc));
        assertTrue(out.contains("会把总价算成负数"), out);
        assertTrue(jdbc.calls.isEmpty());
    }

    @Test
    void draftOrder_discountWithoutReason_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftOrderTool().execute(
                args("customerName", "张伟", "customerPhone", "13800138000",
                        "frameName", "钛架", "framePrice", 680,
                        "discountAmount", 80,
                        "recommendReason", "上次配镜已满两年，建议更换"),
                ctx(jdbc));
        assertTrue(out.contains("打折必须留理由"), out);
        assertTrue(jdbc.calls.isEmpty());
    }

    @Test
    void draftOrder_shallowRecommendReason_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftOrderTool().execute(
                args("customerName", "张伟", "customerPhone", "13800138000",
                        "frameName", "钛架", "framePrice", 680, "recommendReason", "好用"),
                ctx(jdbc));
        assertTrue(out.contains("recommendReason 太短"), out);
        assertTrue(jdbc.calls.isEmpty());
    }

    /** 总价必须由代码算：680 + 980 + 80 - 100 = 1640 */
    @Test
    void draftOrder_totalAmount_shouldBeComputedByCode() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftOrderTool().execute(
                args("customerName", "张伟", "customerPhone", "13800138000",
                        "frameName", "钛架 TR-8801", "framePrice", 680,
                        "lensName", "1.67 非球面", "lensPrice", 980,
                        "processingFee", 80, "discountAmount", 100, "discountReason", "老客回头",
                        "recommendReason", "上次 1.60 镜片已戴 2 年，本次升级 1.67 更薄"),
                ctx(jdbc));
        assertTrue(out.contains("✓ 已生成预开单草稿 #1001"), out);
        assertEquals(1, jdbc.calls.size());
        Object[] a = jdbc.calls.get(0);
        assertEquals("张伟", a[2]);
        assertEquals("13800138000", a[3]);
        // total = 680 + 980 + 80 - 100
        assertEquals(new BigDecimal("1640"), bd(a, 11), "总价必须与逐项单价算出来的一致");
        assertTrue(out.contains("应收合计：¥1640"), out);
    }

    // ══════════ 建档草稿 ══════════

    @Test
    void draftGoods_moreThan20Items_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        List<Map<String, Object>> items = new ArrayList<>();
        for (int i = 0; i < 21; i++) {
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("productName", "商品" + i);
            it.put("suggestedPrice", 100);
            items.add(it);
        }
        String out = new DraftGoodsTool().execute(args("batchName", "大批到货", "items", items), ctx(jdbc));
        assertTrue(out.contains("一次最多 20 个商品"), out);
        assertTrue(jdbc.calls.isEmpty());
    }

    @Test
    void draftGoods_itemWithoutName_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(args("suggestedPrice", 100));
        String out = new DraftGoodsTool().execute(args("batchName", "到货", "items", items), ctx(jdbc));
        assertTrue(out.contains("缺 productName"), out);
        assertTrue(jdbc.calls.isEmpty(), "有一项不合格就不写整批，避免半批脏数据");
    }

    /** 缺价格时宁可留空 + 压低置信度，也不要让模型编一个"看起来合理"的价 */
    @Test
    void draftGoods_unknownPrice_shouldLeaveNullAndLowerConfidence() {
        RecordingJdbc jdbc = new RecordingJdbc();
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(args("productName", "纯钛镜架", "spec", "54□18-145", "quantity", 5));
        String out = new DraftGoodsTool().execute(args("batchName", "到货", "items", items), ctx(jdbc));

        // 第 1 条是批次头，第 2 条起是商品项
        assertEquals(2, jdbc.calls.size());
        Object[] item = jdbc.calls.get(1);
        assertNull(item[8], "价格未知必须留空，不能编");
        assertEquals(new BigDecimal("0.50"), bd(item, 11), "价格未知时置信度要压到 0.50，让审核的人一眼看出是猜的");
        assertTrue(out.contains("建议零售 待定"), out);
        assertTrue(out.contains("没有建议零售价"), out);
    }

    @Test
    void draftGoods_knownPrice_shouldKeepHighConfidence() {
        RecordingJdbc jdbc = new RecordingJdbc();
        List<Map<String, Object>> items = new ArrayList<>();
        items.add(args("productName", "纯钛镜架", "suggestedPrice", 680, "quantity", 10));
        new DraftGoodsTool().execute(args("batchName", "到货", "items", items), ctx(jdbc));
        Object[] item = jdbc.calls.get(1);
        assertEquals(new BigDecimal("680"), bd(item, 8));
        assertEquals(new BigDecimal("0.90"), bd(item, 11));
    }

    // ══════════ 售后方案草稿 ══════════

    @Test
    void draftRefund_shallowSolution_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftRefundTool().execute(
                args("customerName", "张伟", "refundType", "退货退款", "amount", 680,
                        "reason", "镜片装配偏位导致视物变形", "solution", "退款"),
                ctx(jdbc));
        assertTrue(out.contains("solution 太短"), out);
        assertTrue(jdbc.calls.isEmpty());
    }

    @Test
    void draftRefund_unknownType_shouldRefuse() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftRefundTool().execute(
                args("customerName", "张伟", "refundType", "随便处理", "amount", 680,
                        "reason", "镜片装配偏位导致视物变形",
                        "solution", "免费重新加工并包邮寄回，工期 3 天"),
                ctx(jdbc));
        assertTrue(out.contains("不可用") || out.contains("识别不了"), "未知类型应被拒绝: " + out);
        assertTrue(jdbc.calls.isEmpty());
    }

    /** 中文说法归一化：先判「退货」，否则「退货退款」会误命中「退款」 */
    @Test
    void draftRefund_shouldNormalizeChineseTypeNames() {
        RecordingJdbc jdbc = new RecordingJdbc();
        new DraftRefundTool().execute(
                args("customerName", "张伟", "refundType", "退货退款", "amount", 680,
                        "reason", "镜片装配偏位导致视物变形",
                        "solution", "免费重新加工并包邮寄回，工期 3 天"),
                ctx(jdbc));
        assertEquals(1, jdbc.calls.size());
        assertEquals("RETURN", jdbc.calls.get(0)[5]);
    }

    @Test
    void draftRefund_onlyRefund_shouldBeRejected() {
        // 2026-11-24 业务口径：不提供仅退款，退款一律走退货、退货运费顾客承担
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftRefundTool().execute(
                args("orderNo", "SO20261031001", "customerName", "张伟", "customerPhone", "13800138000",
                        "refundType", "仅退款", "amount", 680, "compensationType", "免费返工",
                        "problemType", "加工失误",
                        "reason", "镜片装配偏位导致佩戴视物变形，属本店加工环节问题",
                        "solution", "免费重新加工并顺丰包邮寄回，工期 3 天，附赠护理液一瓶"),
                ctx(jdbc));
        assertTrue(out.contains("✗ 草稿未生成"), out);
        assertTrue(out.contains("不提供仅退款"), out);
        assertTrue(jdbc.calls.isEmpty(), "仅退款不允许落草稿");
    }

    @Test
    void draftRefund_valid_shouldWriteDraft() {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new DraftRefundTool().execute(
                args("orderNo", "SO20261031001", "customerName", "张伟", "customerPhone", "13800138000",
                        "refundType", "退货退款", "amount", 680, "compensationType", "免费返工",
                        "problemType", "加工失误",
                        "reason", "镜片装配偏位导致佩戴视物变形，属本店加工环节问题",
                        "solution", "免费重新加工并顺丰包邮寄回，工期 3 天，附赠护理液一瓶"),
                ctx(jdbc));
        assertTrue(out.contains("✓ 已生成售后方案草稿 #1001"), out);
        assertEquals(1, jdbc.calls.size());
        Object[] a = jdbc.calls.get(0);
        assertEquals("RETURN", a[5]);
        assertEquals(new BigDecimal("680"), bd(a, 6));
        assertTrue(out.contains("不会自动退款"), "必须让模型知道这一步拿不到真退款的入口");
    }

    // ══════════ 只读工具的入参校验 ══════════

    @Test
    void orderQuery_emptyKeyword_shouldTellModelWhatToSend() throws Exception {
        // 只读工具查不到数据字典，但仍然要先挡住「什么都不传就来查」
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new OrderQueryTool().execute(args("mode", "member"), ctx(jdbc));
        assertTrue(out.contains("keyword 为空"), out);
        assertTrue(out.contains("13800138000"), "拒答要给一个能直接照抄的例子，否则模型会瞎猜一轮");
    }

    /** 工具清单必须与代码一致：工具名写错，模型永远调不通 */
    @Test
    void toolNames_shouldBeStableAndUnique() {
        List<String> names = Arrays.asList(
                new OrderQueryTool().name(), new DraftOrderTool().name(),
                new GoodsQueryTool().name(), new DraftGoodsTool().name(),
                new ServiceQueryTool().name(), new DraftRefundTool().name(),
                new SystemHealthTool().name());
        assertEquals(7, new java.util.HashSet<>(names).size(), "工具名不能重复：模型靠名字选工具");
        for (String n : names) {
            assertTrue(n.matches("[a-z_]+"), "工具名必须是小写下划线，收到：" + n);
        }
    }

    /** all 模式下关键词为空会变成 LIKE '%%'，把全店会员都捞出来 —— 必须挡住 */
    @Test
    void orderQuery_allMode_emptyKeyword_shouldRefuse() throws Exception {
        RecordingJdbc jdbc = new RecordingJdbc();
        String out = new OrderQueryTool().execute(args("mode", "all"), ctx(jdbc));
        assertTrue(out.contains("keyword 为空"), out);
        assertTrue(out.contains("all"), "拒答要指明是哪个模式的要求，否则模型不知道该补哪个参数");
        jdbc.sqls.clear();
    }

    /** all 模式拿到关键词时才允许查（这里只验证它不会把空关键词透传到 SQL） */
    @Test
    void orderQuery_allMode_withKeyword_shouldQueryOnce() throws Exception {
        RecordingJdbc jdbc = new RecordingJdbc();
        new OrderQueryTool().execute(args("mode", "all", "keyword", "王芳"), ctx(jdbc));
        // 一次 all 调用 = 会员 + 镜架 + 镜片 三条查询，不该更多
        assertEquals(3, jdbc.calls.size(), "all 模式应该只发三条查询，多了说明在重复查");
        // 关键词必须作为绑定参数传入（形如 %王芳%），不能拼进 SQL 字符串，否则就是注入口子
        for (String sql : jdbc.sqls) {
            assertFalse(sql.contains("王芳"), "关键词拼进 SQL 了，必须改成绑定参数");
        }
        boolean bound = false;
        for (Object[] a : jdbc.calls) {
            for (Object v : a) {
                if (v instanceof String && String.valueOf(v).contains("王芳")) bound = true;
            }
        }
        assertTrue(bound, "关键词应当作为绑定参数出现在入参里");
    }

    /**
     * 示例里不许出现具体客户与具体价格。
     *
     * 2026-11-01 生产实测：few-shot 与 argsExample 里写了「张伟」「680」之后，
     * 店长明明说的是「王芳」，模型照样去查「张伟」，并把示例价格当成真实价格。
     * 开单场景抄错客户或报错价，都是直接损失钱。
     * 这条测试就是防止以后有人图省事把具体值写回示例里。
     */
    @Test
    void examples_shouldNotContainConcreteFakeValues() {
        String[] blocklist = {"张伟", "13800138000", "TR-8801", "川久", "明月", "SO20261031001"};
        List<String> examples = Arrays.asList(
                new OrderQueryTool().argsExample(),
                new DraftOrderTool().argsExample(),
                new DraftGoodsTool().argsExample(),
                new DraftRefundTool().argsExample());
        for (String ex : examples) {
            for (String bad : blocklist) {
                assertFalse(ex.contains(bad),
                        "示例里出现了具体值「" + bad + "」，模型会把它当成真实数据照抄：" + ex);
            }
        }
    }

    /** 这三个工具是「只起草不执行」，绝不能被标成 dangerous 混进真写操作 */
    @Test
    void draftTools_shouldNeverBeDangerous() {
        assertFalse(new DraftOrderTool().dangerous());
        assertFalse(new DraftGoodsTool().dangerous());
        assertFalse(new DraftRefundTool().dangerous());
    }
}
