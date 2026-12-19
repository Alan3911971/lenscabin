package com.lenscabin.saas.api;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.jdbc.Sql;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * SaaS平台API Controller 测试
 * AI试戴/额度查询/充值/调用日志/管理员余额
 */
@SpringBootTest
@AutoConfigureMockMvc
@Sql(value = "/test-data.sql", executionPhase = Sql.ExecutionPhase.BEFORE_TEST_CLASS)
class SaasApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    // ─── AI试戴 ───

    @Test
    void tryon_withoutAuth_shouldReturn4xx() throws Exception {
        mockMvc.perform(post("/api/v1/saas/tryon"))
                .andExpect(status().is4xxClientError());
    }

    // ─── 额度查询 ───

    @Test
    void balance_shouldReturnJson() throws Exception {
        mockMvc.perform(get("/api/v1/saas/balance"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }

    // ─── 充值（需认证，无认证或参数不足时返回4xx） ───

    @Test
    void recharge_withoutAuth_shouldReturn4xx() throws Exception {
        mockMvc.perform(post("/api/v1/saas/balance/recharge"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void recharge_withoutParams_shouldReturn4xx() throws Exception {
        mockMvc.perform(post("/api/v1/saas/balance/recharge")
                        .param("amount", "100"))
                .andExpect(status().is4xxClientError());
    }

    // ─── 调用日志 ───

    @Test
    void callLogs_shouldReturnJson() throws Exception {
        mockMvc.perform(get("/api/v1/saas/call-logs"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }

    // ─── 管理员余额 ───

    @Test
    void adminBalances_shouldReturnJson() throws Exception {
        mockMvc.perform(get("/api/v1/saas/admin/balances"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }
}
