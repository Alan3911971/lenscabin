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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * SaaS产品管理 Controller 测试
 */
@SpringBootTest
// TenantFilter 与被测业务无关，addFilters=false 让请求直达 Controller（同模块 AgentControllerTest 修法）；
// AdminAuthInterceptor 是 HandlerInterceptor 不受影响，withoutAuth_shouldRedirect 仍验证重定向。
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class AdminProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession saasSession() {
        MockHttpSession session = new MockHttpSession();
        // AdminAuthInterceptor 要求 session_user 为 SessionUser 实例，Map 会被判未登录。
        session.setAttribute("session_user", SessionUser.of(1L, "u", "SAAS_ADMIN", 1L, 1L));
        return session;
    }

    @Test
    void productList_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/products"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void productList_withAuth_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/products").session(saasSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/products"));
    }

    @Test
    void productList_withPage_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/products?page=0").session(saasSession()))
                .andExpect(status().isOk());
    }

    @Test
    void productAdd_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/products/add").session(saasSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/product-form"));
    }

    @Test
    void productEdit_withNonExistentId_shouldHandleGracefully() throws Exception {
        // Controller editForm() 对查不到 id 返回 redirect:/admin/products（302），
        // 原断言 200 与实现不符；按真实行为断言重定向，不造 99999 号商品。
        mockMvc.perform(get("/admin/products/edit/99999").session(saasSession()))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void categoriesList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/categories").session(saasSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/categories"));
    }
}
