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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * SaaS产品管理 Controller 测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class AdminProductControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession saasSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("session_user", Map.of("id", 1L, "role", "SAAS_ADMIN"));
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
        mockMvc.perform(get("/admin/products/edit/99999").session(saasSession()))
                .andExpect(status().isOk());
    }

    @Test
    void categoriesList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/categories").session(saasSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/categories"));
    }
}
