package com.lenscabin.admin.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.Map;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 配镜开单(POS) Controller 测试
 * 验证：开单表单/订单列表/订单详情/创建订单/认证
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class StorePosControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession storeSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("session_user", Map.of("id", 1L, "role", "STORE_ADMIN", "storeId", 1L, "factoryId", 1L));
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
        mockMvc.perform(post("/admin/store/pos/save")
                        .session(storeSession())
                        .param("consumerName", "测试客户")
                        .param("consumerPhone", "13800138000")
                        .param("frameId", "1")
                        .param("lensId", "1"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void posSave_withoutConsumerName_shouldRedirect() throws Exception {
        mockMvc.perform(post("/admin/store/pos/save")
                        .session(storeSession())
                        .param("consumerPhone", "13800138000")
                        .param("frameId", "1")
                        .param("lensId", "1"))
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
        mockMvc.perform(post("/admin/store/pos/status")
                        .param("id", "1")
                        .param("status", "PRODUCING"))
                .andExpect(status().is3xxRedirection());
    }
}
