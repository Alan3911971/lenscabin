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
 * 消费者端订单 Controller 测试
 * 结算页/下单/订单列表/订单详情/取消订单
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class OrderControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession loggedInSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("lenscabin_user", Map.of("id", 1L, "username", "testuser"));
        return session;
    }

    // ─── 首页 ───

    @Test
    void homePage_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/"))
                .andExpect(status().isOk())
                .andExpect(view().name("site/index"));
    }

    @Test
    void productsPage_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/products"))
                .andExpect(status().isOk())
                .andExpect(view().name("site/products"));
    }

    @Test
    void productsPage_withCategory_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/products?categoryId=1"))
                .andExpect(status().isOk());
    }

    @Test
    void searchPage_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/search?q=眼镜"))
                .andExpect(status().isOk())
                .andExpect(view().name("site/search"));
    }

    // ─── 结算页（未登录） ───

    @Test
    void checkout_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(get("/order/checkout"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 结算页（已登录） ───

    @Test
    void checkout_withLogin_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/order/checkout").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("site/checkout"));
    }

    // ─── 下单（未登录） ───

    @Test
    void placeOrder_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/order/place")
                        .param("addressId", "1")
                        .param("paymentMethod", "ONLINE"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 下单（已登录） ───

    @Test
    void placeOrder_withLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/order/place")
                        .session(loggedInSession())
                        .param("addressId", "1")
                        .param("paymentMethod", "ONLINE"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 订单列表 ───

    @Test
    void orderList_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(get("/order/list"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void orderList_withLogin_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/order/list").session(loggedInSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("site/orders"));
    }

    // ─── 订单详情 ───

    @Test
    void orderDetail_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(get("/order/detail/1"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 取消订单 ───

    @Test
    void cancelOrder_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(post("/order/cancel/1"))
                .andExpect(status().is3xxRedirection());
    }
}
