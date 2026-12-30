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
        // processing_fee, total_amount, created_by
        assertEquals(2, rows.size());
        assertEquals("大宝", rows.get(0)[2]);
        assertEquals("小宝", rows.get(1)[2]);
        assertEquals(88L, rows.get(0)[7], "锁定镜架 id 必须落库");
        assertEquals("国伟·大宝 1015 C1", rows.get(0)[8], "每张草稿必须使用已选镜架名");
        assertEquals("国伟·大宝 1015 C1", rows.get(1)[8], "第二张草稿同样锁定已选镜架");
        assertEquals(42.0, ((Number) rows.get(0)[9]).doubleValue(), 0.01, "已选镜架单价 42 元必须落库");
        assertEquals(42.0, ((Number) rows.get(1)[9]).doubleValue(), 0.01);
        assertEquals("轻轻松控 156", rows.get(0)[10], "镜片型号原样保留");
        assertEquals(0.0, ((Number) rows.get(0)[12]).doubleValue(), 0.01, "导购未告知实收时不得代算");
        assertEquals(0.0, ((Number) rows.get(1)[12]).doubleValue(), 0.01);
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
        assertTrue(p.contains("实收金额请导购确认"));
    }
}
