package com.lenscabin.admin.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import com.lenscabin.common.entity.SessionUser;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 配镜开单(POS) Controller 测试
 * 验证：开单表单/订单列表/订单详情/创建订单/认证
 */
@SpringBootTest
// TenantFilter 与被测业务无关，addFilters=false 让请求直达 Controller（同模块 AgentControllerTest 修法）；
// AdminAuthInterceptor 不受影响，withoutAuth_shouldRedirect 仍验证重定向。
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class StorePosControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession storeSession() {
        MockHttpSession session = new MockHttpSession();
        // AdminAuthInterceptor 要求 session_user 为 SessionUser 实例，Map 会被判未登录。
        session.setAttribute("session_user", SessionUser.of(1L, "u", "STORE_ADMIN", 1L, 1L));
        return session;
    }

    // ─── 未认证 ───

    @Test
    void posCreate_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/store/pos/create"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void posOrders_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/store/pos/orders"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 开单表单页 ───

    @Test
    void posCreate_withAuth_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/pos/create").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/pos/create"));
    }

    @Test
    void posCreate_shouldHaveModelAttributes() throws Exception {
        mockMvc.perform(get("/admin/store/pos/create").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(model().attributeExists("frames"))
                .andExpect(model().attributeExists("lenses"));
    }

    // ─── 订单列表 ───

    @Test
    void posOrders_all_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/pos/orders").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/pos/orders"));
    }

    @Test
    void posOrders_filterStore_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/pos/orders?source=STORE").session(storeSession()))
                .andExpect(status().isOk());
    }

    @Test
    void posOrders_filterOnline_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/pos/orders?source=ONLINE").session(storeSession()))
                .andExpect(status().isOk());
    }

    // ─── 下单 ───

    @Test
    void posSave_withValidData_shouldRedirect() throws Exception {
        // paymentMethod 是 Controller save() 的必填 @RequestParam（无 default），须提供。
        mockMvc.perform(post("/admin/store/pos/save")
                        .session(storeSession())
                        .param("consumerName", "测试客户")
                        .param("consumerPhone", "13800138000")
                        .param("frameId", "1")
                        .param("lensId", "1")
                        .param("paymentMethod", "CASH"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void posSave_withoutConsumerName_shouldRedirect() throws Exception {
        // 保留「缺消费者姓名」语义：consumerName 传空串（参数存在，值为空），补必填 paymentMethod，
        // 让请求走到 Controller 业务校验分支（ consumerName 为空→重定向），而非参数绑定 400。
        mockMvc.perform(post("/admin/store/pos/save")
                        .session(storeSession())
                        .param("consumerName", "")
                        .param("consumerPhone", "13800138000")
                        .param("frameId", "1")
                        .param("lensId", "1")
                        .param("paymentMethod", "CASH"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 订单详情 ───

    @Test
    void posDetail_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/store/pos/detail/1"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void posDetail_withNonExistentId_shouldHandleGracefully() throws Exception {
        mockMvc.perform(get("/admin/store/pos/detail/99999").session(storeSession()))
                .andExpect(status().isOk());
    }

    // ─── 订单状态更新 ───

    @Test
    void posStatusUpdate_withoutAuth_shouldRedirect() throws Exception {
        // 原 URL /admin/store/pos/status 全仓不存在；StorePosController 的真实 POST 映射是 /save。
        // 本用例验证「该端点需认证」：无 session 时 AdminAuthInterceptor 在 Controller 之前返回 302。
        mockMvc.perform(post("/admin/store/pos/save")
                        .param("id", "1")
                        .param("status", "PRODUCING"))
                .andExpect(status().is3xxRedirection());
    }
}
