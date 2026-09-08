package com.lenscabin.site.controller;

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
 * 购物车 Controller 测试
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class CartControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession loggedInSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("lenscabin_user", Map.of("id", 1L, "username", "testuser"));
        return session;
    }

    // ─── 购物车页 ───

    @Test
    void cartPage_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(get("/cart"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void cartPage_withLogin_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/cart").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("site/cart"));
    }

    // ─── 添加购物车 ───

    @Test
    void addToCart_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/cart/add")
                        .param("productId", "1")
                        .param("quantity", "1"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void addToCart_withLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/cart/add")
                        .session(loggedInSession())
                        .param("productId", "1")
                        .param("quantity", "1"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 更新购物车 ───

    @Test
    void updateCart_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/cart/update")
                        .param("productId", "1")
                        .param("quantity", "2"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 移除购物车 ───

    @Test
    void removeFromCart_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/cart/remove")
                        .param("productId", "1"))
                .andExpect(status().is3xxRedirection());
    }
}
