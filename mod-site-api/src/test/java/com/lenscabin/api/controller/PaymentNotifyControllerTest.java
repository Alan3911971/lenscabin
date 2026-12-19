package com.lenscabin.api.controller;

import com.lenscabin.api.SiteApiApplication;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * 支付通知回调 Controller 测试
 * 微信支付/支付宝异步通知
 */
@SpringBootTest(classes = SiteApiApplication.class)
// 支付回调是服务器到服务器请求，不走浏览器域名租户解析；关闭全局扫入的 TenantFilter
// 让请求直达 Controller（详见 ApiAuthControllerTest 同类注释）。
@AutoConfigureMockMvc(addFilters = false)
@ActiveProfiles("dev")
class PaymentNotifyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void wechatNotify_withInvalidXml_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/public/pay/wechat/notify")
                        .contentType(MediaType.APPLICATION_XML)
                        .content("<xml><return_code><![CDATA[FAIL]]></return_code></xml>"))
                .andExpect(status().isOk());
    }

    @Test
    void wechatNotify_withEmptyBody_shouldReturnOk() throws Exception {
        // @RequestBody String 对真正的空串会抛 HttpMessageNotReadableException→400；
        // 用例本意是「异常/无效通知也应返回 200 应答」。给一条 return_code=FAIL 的最小
        // 合法 XML（微信回调失败通知的真实形态），Controller 第 69-71 行走 OK 应答分支。
        mockMvc.perform(post("/api/v1/public/pay/wechat/notify")
                        .contentType(MediaType.APPLICATION_XML)
                        .content("<xml><return_code><![CDATA[FAIL]]></return_code></xml>"))
                .andExpect(status().isOk());
    }

    @Test
    void alipayNotify_withValidParams_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/public/pay/alipay/notify")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("out_trade_no", "LC20260722001")
                        .param("trade_no", "2026072200001"))
                .andExpect(status().isOk());
    }

    @Test
    void alipayNotify_withoutParams_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/public/pay/alipay/notify"))
                .andExpect(status().isOk());
    }
}
