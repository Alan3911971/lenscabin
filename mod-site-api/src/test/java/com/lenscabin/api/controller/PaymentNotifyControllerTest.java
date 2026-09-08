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
@AutoConfigureMockMvc
@ActiveProfiles("dev")
class PaymentNotifyControllerTest {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void wechatNotify_withInvalidXml_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/pay/notify/wechat")
                        .contentType(MediaType.APPLICATION_XML)
                        .content("<xml><return_code><![CDATA[FAIL]]></return_code></xml>"))
                .andExpect(status().isOk());
    }

    @Test
    void wechatNotify_withEmptyBody_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/pay/notify/wechat")
                        .contentType(MediaType.APPLICATION_XML)
                        .content(""))
                .andExpect(status().isOk());
    }

    @Test
    void alipayNotify_withValidParams_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/pay/notify/alipay")
                        .param("trade_status", "TRADE_SUCCESS")
                        .param("out_trade_no", "LC20260722001")
                        .param("trade_no", "2026072200001"))
                .andExpect(status().isOk());
    }

    @Test
    void alipayNotify_withoutParams_shouldReturnOk() throws Exception {
        mockMvc.perform(post("/api/v1/pay/notify/alipay"))
                .andExpect(status().isOk());
    }
}
