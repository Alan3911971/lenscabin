package com.lenscabin.api.controller;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 试镜舱设备API Controller 测试
 * 设备激活/心跳/绑定/试镜记录/状态
 */
@SpringBootTest
// 设备 API 测试不依赖多租户域名解析；关闭全局扫入的 TenantFilter 让请求直达 Controller
// （详见 ApiAuthControllerTest 同类注释）。
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class TryonDeviceApiControllerTest {

    @Autowired
    private MockMvc mockMvc;

    // ─── 激活 ───

    @Test
    void activate_withoutParams_shouldReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/device/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void activate_withInvalidSn_shouldReturn404() throws Exception {
        mockMvc.perform(post("/api/v1/device/activate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceSn\":\"NONEXISTENT\",\"deviceKey\":\"dummy\"}"))
                .andExpect(status().is4xxClientError());
    }

    // ─── 心跳 ───

    @Test
    void heartbeat_withoutSn_shouldReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/device/heartbeat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ─── 绑定 ───

    @Test
    void bind_withoutParams_shouldReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/device/bind")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ─── 试镜 ───

    @Test
    void tryon_withoutParams_shouldReturn400() throws Exception {
        mockMvc.perform(post("/api/v1/device/tryon")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isBadRequest());
    }

    // ─── 状态查询 ───

    @Test
    void deviceStatus_withoutSn_shouldReturn400() throws Exception {
        // 原用例传 ?deviceSn=（空串），Spring 视为「参数存在、值为空」，会进入 Controller
        // findByDeviceSn("") 返回 404；真正「withoutSn」应不带该参数，触发
        // MissingServletRequestParameterException→400。
        mockMvc.perform(get("/api/v1/device/status"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void deviceStatus_withInvalidSn_shouldReturn404() throws Exception {
        mockMvc.perform(get("/api/v1/device/status").param("deviceSn", "INVALID"))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void deviceStatus_shouldReturnJson() throws Exception {
        // 前置夹具：heartbeat 对不存在的 deviceSn 会自动建档（Controller 第 97-111 行），
        // 走真实接口建档而非直接塞库，避免造数据；随后查 status 得 200 + JSON。
        mockMvc.perform(post("/api/v1/device/heartbeat")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"deviceSn\":\"TC-001\"}"))
                .andExpect(status().isOk());
        mockMvc.perform(get("/api/v1/device/status").param("deviceSn", "TC-001"))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("application/json"));
    }
}
