package com.lenscabin.site.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 消费者端认证 Controller 测试
 * 登录/注册/个人中心/密码修改/退出
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class AuthControllerTest {

    @Autowired
    private MockMvc mockMvc;

    // ─── 登录页 ───

    @Test
    void loginPage_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/login"))
                .andExpect(status().isOk())
                .andExpect(view().name("site/login"));
    }

    @Test
    void login_withValidCredentials_shouldRedirect() throws Exception {
        mockMvc.perform(post("/login")
                        .param("username", "admin")
                        .param("password", "admin123"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void login_withWrongPassword_shouldReturnOkWithError() throws Exception {
        mockMvc.perform(post("/login")
                        .param("username", "admin")
                        .param("password", "wrongpass"))
                .andExpect(status().isOk());
    }

    // ─── 注册页 ───

    @Test
    void registerPage_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/register"))
                .andExpect(status().isOk())
                .andExpect(view().name("site/register"));
    }

    @Test
    void register_withValidData_shouldRedirect() throws Exception {
        mockMvc.perform(post("/register")
                        .param("username", "testuser_" + System.currentTimeMillis())
                        .param("password", "Test123!@#")
                        .param("phone", "13900139000"))
                .andExpect(status().is3xxRedirection());
    }

    @Test
    void register_withDuplicateUsername_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/register")
                        .param("username", "admin")
                        .param("password", "Test123!@#")
                        .param("phone", "13900139001"))
                .andExpect(status().isOk());
    }

    // ─── 个人中心（未登录） ───

    @Test
    void profile_withoutLogin_shouldRedirect() throws Exception {
        mockMvc.perform(get("/profile"))
                .andExpect(status().is3xxRedirection());
    }

    // ─── 退出 ───

    @Test
    void logout_shouldRedirect() throws Exception {
        mockMvc.perform(get("/logout"))
                .andExpect(status().is3xxRedirection());
    }
}
