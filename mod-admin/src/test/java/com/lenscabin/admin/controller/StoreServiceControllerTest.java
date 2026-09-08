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
 * 门店综合服务 Controller 测试
 * 预约/维修/退换货/交接班/回访/通知
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class StoreServiceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession storeSession() {
        MockHttpSession session = new MockHttpSession();
        session.setAttribute("session_user", Map.of("id", 1L, "role", "STORE_ADMIN", "storeId", 1L, "factoryId", 1L));
        return session;
    }

    // ─── 预约 ───

    @Test
    void appointmentList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/appointment").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/appointment-list"));
    }

    @Test
    void appointmentList_withType_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/appointment?type=PENDING").session(storeSession()))
                .andExpect(status().isOk());
    }

    // ─── 维修 ───

    @Test
    void repairList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/service/repair").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/repair-list"));
    }

    // ─── 退换货 ───

    @Test
    void refundList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/service/refund").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/refund-list"));
    }

    // ─── 交接班 ───

    @Test
    void shiftList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/service/shift").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/shift-list"));
    }

    // ─── 回访 ───

    @Test
    void followupList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/service/followup").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/followup-list"));
    }

    // ─── 通知 ───

    @Test
    void notifyList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/notify").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/notify-list"));
    }

    // ─── 数据报表 ───

    @Test
    void reportDashboard_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/report").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/report-dashboard"));
    }

    // ─── 取镜 ───

    @Test
    void pickupList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/pickup").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/pickup-list"));
    }

    // ─── 未认证 ───

    @Test
    void service_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/store/appointment"))
                .andExpect(status().is3xxRedirection());
    }
}
