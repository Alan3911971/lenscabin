package com.lenscabin.ai.agent;

import com.lenscabin.ai.core.AgentRequest;
import com.lenscabin.ai.core.AgentResponse;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.test.util.ReflectionTestUtils;

import java.sql.PreparedStatement;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 智能开单「先选镜架 → 拍照参数 → 按人拆多张草稿」契约测试（LC-APP-ORDER-FRAME-1230）。
 *
 * 覆盖：
 * 1. 手写销货单含两位顾客（大宝/小宝）时输出 drafts 数组，逐条落库返回全部 draftIds；
 * 2. 入口页已选镜架强制锁定到每张草稿的 frameName / frameId / framePrice；
 * 3. 镜片型号里的数字（「轻轻松控 156」）不被当成实收金额，实收为 0 待导购确认；
 * 4. 单顾客仍走顶层字段，向后兼容。
 */
class OrderAssistMultiDraftTest {

    /** 用固定 AI 回复替换真实模型调用，只测落库与字段锁定逻辑 */
    private static class StubAgent extends OrderAssistAgent {
        private final String reply;
        String lastInput;

        StubAgent(String reply) { this.reply = reply; }

        @Override
        protected String callAiModel(AgentRequest request, String userInput, int maxTokens) {
            this.lastInput = userInput;
            return reply;
        }
    }

    private static final String TWO_CUSTOMERS = """
            {
              "drafts": [
                {
                  "customerName": "大宝",
                  "prescription": {"rightSph":-2.25,"leftSph":-2.00,"leftCyl":-0.25,"leftAxis":100,"pd":55},
                  "frameName": "国伟·大宝 1015 C1",
                  "framePrice": 42,
                  "lensName": "轻轻松控 156",
                  "actualAmount": null,
                  "missingInfo": ["实收金额请导购确认"]
                },
                {
                  "customerName": "小宝",
                  "prescription": {"rightSph":-3.00,"leftSph":-2.00,"leftCyl":-1.00,"leftAxis":5,"pd":50},
                  "frameName": "小宝 1008 C2",
                  "framePrice": 42,
                  "lensName": "轻轻松控 156",
                  "actualAmount": null,
                  "missingInfo": ["实收金额请导购确认", "PD 有涂改，请复核"]
                }
              ]
            }
            """;

    @Test
    void selectedFrame_isLockedIntoEveryDraft() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AtomicInteger seq = new AtomicInteger(100);
        List<Object[]> rows = new ArrayList<>();
        when(jdbc.update(any(org.springframework.jdbc.core.PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenAnswer(inv -> {
                    org.springframework.jdbc.core.PreparedStatementCreator creator = inv.getArgument(0);
                    GeneratedKeyHolder kh = inv.getArgument(1);
                    List<Object> args = new ArrayList<>();
                    PreparedStatement ps = (PreparedStatement) java.lang.reflect.Proxy.newProxyInstance(
                            PreparedStatement.class.getClassLoader(),
                            new Class<?>[]{PreparedStatement.class},
                            (proxy, method, a) -> {
                                if ("setObject".equals(method.getName())) args.add(a[1]);
                                return null;
                            });
                    java.sql.Connection conn = (java.sql.Connection) java.lang.reflect.Proxy.newProxyInstance(
                            java.sql.Connection.class.getClassLoader(),
                            new Class<?>[]{java.sql.Connection.class},
                            (proxy, method, a) -> "prepareStatement".equals(method.getName()) ? ps : null);
                    creator.createPreparedStatement(conn);
                    rows.add(args.toArray());
                    kh.getKeyList().add(java.util.Collections.singletonMap("GENERATED_KEY", seq.incrementAndGet()));
                    return 1;
                });

        StubAgent agent = new StubAgent(TWO_CUSTOMERS);
        ReflectionTestUtils.setField(agent, "jdbc", jdbc);

        AgentRequest req = new AgentRequest();
        req.setStoreId(1L);
        req.setUserId(2L);
        req.setAgentType("ORDER_ASSIST");
        req.setUserInput("识别这张销货单");
        Map<String, Object> frame = new HashMap<>();
        frame.put("id", 88L);
        frame.put("name", "国伟·大宝 1015 C1");
        frame.put("price", 42.0);
        req.getContext().put("selectedFrame", frame);

        AgentResponse resp = agent.handle(req);
        assertTrue(resp.isSuccess());
        assertEquals(2, resp.getDraftIds().size(), "两位顾客必须拆成两张草稿");
        assertEquals(resp.getDraftIds().get(0), resp.getDraftId(), "首张仍兼容旧 draftId");
        assertTrue(resp.getMessage().contains("2 张"), "摘要应写明拆单数");
        assertTrue(resp.getMessage().contains("大宝") && resp.getMessage().contains("小宝"));
        assertTrue(agent.lastInput.contains("导购已选定镜架"), "已选镜架必须注入模型输入");
        assertTrue(agent.lastInput.contains("国伟·大宝 1015 C1"));

        // INSERT 列顺序：store_id, agent_type, customer_name, customer_phone, prescription,
        // prescription_image, items_json, frame_id, frame_name, frame_price, lens_name,
        // lens_price, processing_fee, total_amount, recommend_reason, created_by
        assertEquals(2, rows.size());
        assertEquals("大宝", rows.get(0)[2]);
        assertEquals("小宝", rows.get(1)[2]);
        assertEquals(88L, rows.get(0)[7], "锁定镜架 id 必须落库");
        assertEquals("国伟·大宝 1015 C1", rows.get(0)[8], "每张草稿必须使用已选镜架名");
        assertEquals("国伟·大宝 1015 C1", rows.get(1)[8], "第二张草稿同样锁定已选镜架");
        assertEquals(42.0, ((Number) rows.get(0)[9]).doubleValue(), 0.01, "已选镜架单价 42 元必须落库");
        assertEquals(42.0, ((Number) rows.get(1)[9]).doubleValue(), 0.01);
        assertEquals("轻轻松控 156", rows.get(0)[10], "镜片型号原样保留");
        assertEquals(0.0, ((Number) rows.get(0)[13]).doubleValue(), 0.01, "导购未告知实收时不得代算");
        assertEquals(0.0, ((Number) rows.get(1)[13]).doubleValue(), 0.01);
    }

    @Test
    void singleCustomer_stillUsesTopLevelFields() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        AtomicInteger seq = new AtomicInteger(200);
        when(jdbc.update(any(org.springframework.jdbc.core.PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenAnswer(inv -> {
                    GeneratedKeyHolder kh = inv.getArgument(1);
                    kh.getKeyList().add(java.util.Collections.singletonMap("GENERATED_KEY", seq.incrementAndGet()));
                    return 1;
                });
        StubAgent agent = new StubAgent("""
                {"customerName":"张三","frameName":"F-2081","lensName":"轻轻松控 156",
                 "actualAmount":980,"prescription":{"rightSph":-3.0,"leftSph":-2.5}}
                """);
        ReflectionTestUtils.setField(agent, "jdbc", jdbc);
        AgentRequest req = new AgentRequest();
        req.setStoreId(1L);
        req.setUserInput("张三 右眼300 左眼250 实收980");
        AgentResponse resp = agent.handle(req);
        assertTrue(resp.isSuccess());
        assertEquals(1, resp.getDraftIds().size());
        assertEquals("张三", resp.getDraftData().get("customerName"));
        assertNull(agent.lastInput.contains("导购已选定镜架") ? "locked" : null);
    }

    @Test
    void prompt_coversHandwrittenRules() {
        String p = new OrderAssistAgent().getSystemPrompt();
        assertTrue(p.contains("drafts 数组"));
        assertTrue(p.contains("84÷2=42"));
        assertTrue(p.contains("R-300"));
        assertTrue(p.contains("轻轻松控 156"));
        assertTrue(p.contains("导购已选定镜架"));
        assertTrue(p.contains("待导购核对"));
    }

    /* ================= 2026-12-30 生产实测缺陷回归 =================
     * 实测（草稿 #26/#27）：处方全对、拆单正确，但
     *   ① framePrice 落 0 —— 输出模板里根本没有 framePrice 字段，模型不会输出；
     *   ② notes/missingInfo 全丢 —— saveDraft 的 INSERT 列清单不含这两项；
     *   ③ 镜架名只读出「1008 C2」，丢了「小宝」前缀。
     * 下面三项分别锁死。 */

    /** ② notes + missingInfo 必须合成一段落进 recommend_reason，导购才看得到 AI 读了什么 */
    @Test
    void notesAndMissingInfo_mustBePersisted() {
        JdbcTemplate jdbc = mock(JdbcTemplate.class);
        List<Object[]> rows = new ArrayList<>();
        AtomicInteger seq = new AtomicInteger(300);
        when(jdbc.update(any(org.springframework.jdbc.core.PreparedStatementCreator.class), any(KeyHolder.class)))
                .thenAnswer(inv -> {
                    org.springframework.jdbc.core.PreparedStatementCreator creator = inv.getArgument(0);
                    GeneratedKeyHolder kh = inv.getArgument(1);
                    List<Object> args = new ArrayList<>();
                    PreparedStatement ps = (PreparedStatement) java.lang.reflect.Proxy.newProxyInstance(
                            PreparedStatement.class.getClassLoader(),
                            new Class<?>[]{PreparedStatement.class},
                            (proxy, method, a) -> {
                                if ("setObject".equals(method.getName())) args.add(a[1]);
                                return null;
                            });
                    java.sql.Connection conn = (java.sql.Connection) java.lang.reflect.Proxy.newProxyInstance(
                            java.sql.Connection.class.getClassLoader(),
                            new Class<?>[]{java.sql.Connection.class},
                            (proxy, method, a) -> "prepareStatement".equals(method.getName()) ? ps : null);
                    creator.createPreparedStatement(conn);
                    rows.add(args.toArray());
                    kh.getKeyList().add(java.util.Collections.singletonMap("GENERATED_KEY", seq.incrementAndGet()));
                    return 1;
                });

        StubAgent agent = new StubAgent("""
                {"customerName":"大宝",
                 "prescription":{"rightSph":-2.25,"leftSph":-2.00,"leftCyl":-0.25,"leftAxis":100,"pd":55},
                 "frameName":"国伟·大宝 1015 C1","framePrice":42,
                 "lensName":"轻轻松控 156 PMc","actualAmount":0,
                 "notes":"销货单原文摘录：大宝 国伟·大宝 1015 C1；镜架 84 元为两副共价，按 42 元/副均摊，待导购核对",
                 "missingInfo":["单据实收 1130 元为多人合计，请导购按人确认"]}
                """);
        ReflectionTestUtils.setField(agent, "jdbc", jdbc);
        AgentRequest req = new AgentRequest();
        req.setStoreId(1L);
        req.setUserInput("识别这张销货单");
        AgentResponse resp = agent.handle(req);
        assertTrue(resp.isSuccess());

        assertEquals(1, rows.size());
        Object reason = rows.get(0)[14];
        assertNotNull(reason, "notes/missingInfo 必须落 recommend_reason，不能丢");
        String text = String.valueOf(reason);
        assertTrue(text.contains("销货单原文摘录"), "AI 原文摘录必须保留");
        assertTrue(text.contains("42 元/副均摊"), "均摊说明必须保留");
        assertTrue(text.contains("待复核/缺项"), "缺项必须带标签，便于导购识别");
        assertTrue(text.contains("多人合计"), "多人合计的实收提示必须保留");
    }

    /** ① 输出模板必须含 framePrice 字段 —— 缺字段模型就不会输出，42 永远落 0 */
    @Test
    void promptTemplate_mustDeclareFramePriceField() {
        String p = new OrderAssistAgent().getSystemPrompt();
        assertTrue(p.contains("\"framePrice\""),
                "输出格式模板必须声明 framePrice，否则模型不会输出该字段（生产实测落 0）");
        assertTrue(p.contains("\"lensPrice\""), "输出格式模板必须声明 lensPrice");
        assertTrue(p.contains("单副单价"), "必须说明 framePrice 是单副单价而非共价");
        assertTrue(p.contains("必须真的写进输出 JSON"),
                "必须强调 framePrice 要写进 JSON 字段，只写在 notes 等于没给");
    }

    /** 销货单多人合计的实收，绝不能填进单张草稿、也绝不能自行按人均摊 */
    @Test
    void prompt_forbidsSplittingSharedTotal() {
        String p = new OrderAssistAgent().getSystemPrompt();
        assertTrue(p.contains("多人合计"), "必须区分单据上的多人合计实收");
        assertTrue(p.contains("绝不能"), "必须明令禁止把合计填进单张草稿");
        assertTrue(p.contains("不得自行加总"), "必须禁止自行加总/估算实收");
        assertTrue(p.contains("连同前缀一起读全"), "镜架名必须连前缀读全（实测丢了「小宝」）");
        assertTrue(p.contains("不得自行补出姓氏"), "顾客姓名不得自行补全（实测补成了「苏国华」）");
    }

    /** 销货单上明确写着这位顾客的实收时，允许原样抄入（与口述场景规则区分） */
    @Test
    void prompt_allowsSlipAmountButRequiresReview() {
        String p = new OrderAssistAgent().getSystemPrompt();
        assertTrue(p.contains("已成交凭证"), "必须区分销货单（已成交凭证）与口述两种来源");
        assertTrue(p.contains("实收取自单据，请导购核对"), "抄入单据实收时必须标注待核对");
    }

    /** 坑 2026-12-30-20：运费 6÷2=3 漏掉 + 编造 LC-001 把 42 元镜架挂成 288 元商品 */
    @Test
    void prompt_coversFreightAndForbidsFabricatedCodes() {
        String p = new OrderAssistAgent().getSystemPrompt();
        assertTrue(p.contains("运费按副均摊"), "必须写明运费按副数均摊");
        assertTrue(p.contains("6÷2=3"), "必须给出运费 6 元两副均摊 3 元的口径");
        assertTrue(p.contains("520 + 42 + 3 = 565.00"), "必须写明单副金额由单据明细还原为 565");
        assertTrue(p.contains("有逐项明细的多人合计"), "1130 是有明细合计，不得误判为无明细多人合计");
        assertTrue(p.contains("严禁凭空编造 LC-001"), "必须禁止手写销货单编造商品编码");
        assertTrue(p.contains("items 一律填 []"), "手写销货单无编码时 items 必须留空");
        assertTrue(p.contains("\"items\": []"), "输出模板不得拿 LC-001 诱导模型编造编码");
    }
}
