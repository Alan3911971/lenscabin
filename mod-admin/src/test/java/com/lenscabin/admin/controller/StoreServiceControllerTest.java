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
 * 门店综合服务 Controller 测试
 * 预约/维修/退换货/交接班/回访/通知
 */
@SpringBootTest
// TenantFilter 与被测业务无关，addFilters=false 让请求直达 Controller（同模块 AgentControllerTest 修法）；
// AdminAuthInterceptor 不受影响，withoutAuth_shouldRedirect 仍验证重定向。
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class StoreServiceControllerTest {

    @Autowired
    private MockMvc mockMvc;

    private MockHttpSession storeSession() {
        MockHttpSession session = new MockHttpSession();
        // AdminAuthInterceptor 要求 session_user 为 SessionUser 实例，Map 会被判未登录。
        session.setAttribute("session_user", SessionUser.of(1L, "u", "STORE_ADMIN", 1L, 1L));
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

    // ─── 退换货：旧入口跳转新版退款管理 ───

    @Test
    void refundList_shouldRedirectToRefunds() throws Exception {
        mockMvc.perform(get("/admin/store/service/refund").session(storeSession()))
                .andExpect(status().is3xxRedirection())
                .andExpect(redirectedUrl("/admin/store/refunds"));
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
        // notify-list 视图由 StoreServiceController 的 /admin/store/service/notify 返回；
        // /admin/store/notify 命中 StoreNotifyPageController，返回 admin/store/notify（另一页面）。
        mockMvc.perform(get("/admin/store/service/notify").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/notify-list"));
    }

    // ─── 数据报表 ───

    @Test
    void reportDashboard_shouldReturnOk() throws Exception {
        // report-dashboard 视图由 StoreReportController 的 /admin/store/report/dashboard 返回；
        // /admin/store/report 返回 admin/store/report（报表主页，另一页面）。
        mockMvc.perform(get("/admin/store/report/dashboard").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/report-dashboard"));
    }

    // ─── 取镜 ───

    @Test
    void pickupList_shouldReturnOk() throws Exception {
        mockMvc.perform(get("/admin/store/pickup").session(storeSession()))
                .andExpect(status().isOk())
                .andExpect(view().name("admin/store/pickup"));
    }

    // ─── 未认证 ───

    @Test
    void service_withoutAuth_shouldRedirect() throws Exception {
        mockMvc.perform(get("/admin/store/appointment"))
                .andExpect(status().is3xxRedirection());
    }
}
