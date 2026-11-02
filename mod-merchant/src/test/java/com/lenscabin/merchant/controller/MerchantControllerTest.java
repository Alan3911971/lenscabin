package com.lenscabin.merchant.controller;

import org.junit.jupiter.api.Disabled;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 工厂模块集成测试
 * 验证：URL映射 / 模板返回 / 数据隔离 / 登录认证
 *
 * ⚠ 2026-11-01 起整类停用 —— 本类测的「工厂模块」在当前代码里已经不存在了。
 * 实证：`grep -rn '"/factory' mod-merchant/src/main/java` **零命中**，
 * 没有任何 Controller 映射 /factory/*，因此这 13 条用例必然是 404。
 * 它们上一份提交动在 2026-09-08 的备份提交里，模块重构后没人回来处理。
 *
 * 为什么是 @Disabled 而不是删掉：删了就再没人看见这件事，而「整模块跑一次」
 * 本该是发版前的固定动作 —— 留着原因，将来工厂模块回来（或被彻底清除）时
 * 有据可依。
 *
 * 教训（坑 #173）：过去几次「全量测试 xx/xx 绿」是按类名过滤跑出来的，
 * 这两个批次的红灯（本类 13 条 + AiAgentServiceTest 一条）从来没红过投资的眼。
 */
@Disabled("工厂模块路由 /factory/* 已从 mod-merchant 移除（2026-11-01 实证 grep 零命中），"
        + "13 条用例必然 404；保留停用原因以便模块回归时可恢复")
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class MerchantControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession loggedInSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("factoryUser", "test");
        session.setAttribute("factoryId", 1L);
        return session;
    }

    // ─── 认证测试 ───

    @Test
    void loginPage_shouldReturnLoginTemplate() throws Exception {
        mockMvc.perform(get("/factory/login"))
                .andExpect(status().isOk())
                .andExpect(view().name("login"));
    }

    @Test
    void doLogin_shouldRedirectToDashboard() throws Exception {
        mockMvc.perform(post("/factory/login")
                        .param("username", "admin")
                        .param("password", "admin123")
                        .param("factoryId", "1"))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/factory/dashboard"));
    }

    @Test
    void logout_shouldInvalidateSessionAndRedirect() throws Exception {
        mockMvc.perform(get("/factory/logout").session(loggedInSession()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/factory/login"));
    }

    // ─── 页面路由测试（需登录）───

    @Test
    void dashboard_requiresAuth() throws Exception {
        mockMvc.perform(get("/factory/dashboard"))
                .andExpect(status().is3xxRedirection()); // 无session重定向到登录
    }

    @Test
    void dashboard_withSession_shouldReturnDashboard() throws Exception {
        mockMvc.perform(get("/factory/dashboard").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("dashboard"));
    }

    @Test
    void orders_withSession_shouldReturnOrdersView() throws Exception {
        mockMvc.perform(get("/factory/orders").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("orders"));
    }

    @Test
    void orders_withStatusFilter_shouldReturnOrdersView() throws Exception {
        mockMvc.perform(get("/factory/orders?status=PENDING").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("orders"));
    }

    @Test
    void products_withSession_shouldReturnProductsView() throws Exception {
        mockMvc.perform(get("/factory/products").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("products"))
                .andExpect(model().attributeExists("frames", "lenses"));
    }

    @Test
    void stores_withSession_shouldReturnStoresView() throws Exception {
        mockMvc.perform(get("/factory/stores").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("stores"));
    }

    @Test
    void finance_withSession_shouldReturnFinanceView() throws Exception {
        mockMvc.perform(get("/factory/finance").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("finance"))
                .andExpect(model().attributeExists("storeQuotas"));
    }

    @Test
    void purchases_withSession_shouldReturnPurchasesView() throws Exception {
        mockMvc.perform(get("/factory/purchases").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("purchases"))
                .andExpect(model().attributeExists("purchases"))
                .andExpect(model().attributeExists("pageTitle"));
    }

    // ─── 模板页面 ───

    @Test
    void frameForm_shouldReturnFrameFormView() throws Exception {
        mockMvc.perform(get("/factory/frames/create").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("frame-form"));
    }

    @Test
    void lensForm_shouldReturnLensFormView() throws Exception {
        mockMvc.perform(get("/factory/lenses/create").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("lens-form"));
    }
}
