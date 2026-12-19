package com.lenscabin.saas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * 统一支付服务测试
 *
 * 测试策略:
 * - SIM 模式（无配置Key）: 验证降级模拟返回正确结构
 * - 真实模式（mock HttpClient）: 验证HTTP调用和签名逻辑
 */
class PaymentServiceTest {

    private PaymentService paymentService;
    private HttpClient mockHttpClient;

    @BeforeEach
    void setUp() {
        mockHttpClient = mock(HttpClient.class);
        paymentService = new PaymentService(mockHttpClient);
    }

    // ════════════════════════════════════════════════════════════════
    // SIM 模式测试（无配置Key，自动降级）
    // ════════════════════════════════════════════════════════════════

    @Test
    void testSimWechatPayReturnsSuccess() {
        Map<String, Object> result = paymentService.createPayment("WECHAT", "ORD001", 99.99, "测试商品", "mock-openid");

        assertTrue((Boolean) result.get("success"));
        assertEquals("WECHAT", result.get("channel"));
        assertNotNull(result.get("prepayId"));
        assertTrue(((String) result.get("prepayId")).startsWith("prepay_sim_"));
    }

    @Test
    void testSimAlipayReturnsSuccess() {
        Map<String, Object> result = paymentService.createPayment("ALIPAY", "ORD002", 50.00, "测试商品", null);

        assertTrue((Boolean) result.get("success"));
        assertEquals("ALIPAY", result.get("channel"));
        assertNotNull(result.get("qrCode"));
        assertTrue(((String) result.get("qrCode")).startsWith("alipay_qr_sim_"));
    }

    @Test
    void testSimQueryStatus() {
        Map<String, Object> result = paymentService.queryStatus("WECHAT", "ORD001");

        assertEquals("WECHAT", result.get("channel"));
        assertEquals("PAID", result.get("status"));
        assertNotNull(result.get("paidAt"));
    }

    @Test
    void testUnsupportedChannel() {
        Map<String, Object> result = paymentService.createPayment("BITCOIN", "ORD003", 100, "test", null);

        assertFalse((Boolean) result.get("success"));
        assertTrue(((String) result.get("error")).contains("不支持的支付渠道"));
    }

    @Test
    void testIsNotConfiguredByDefault() {
        assertFalse(paymentService.isWechatConfigured());
        assertFalse(paymentService.isAlipayConfigured());
    }

    // ════════════════════════════════════════════════════════════════
    // 微信支付模式（mock HTTP）
    // ════════════════════════════════════════════════════════════════

    @Test
    void testWechatPayCallsApiAndReturnsPrepayId() throws Exception {
        // 配置微信支付
        paymentService.configWechat("mch123", "apiV3Key_abc123", "wxAppId", "https://example.com");

        // mock HTTP 响应
        @SuppressWarnings("unchecked")
        HttpResponse<String> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn("{\"prepay_id\":\"wx_prepay_abc123\"}");
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        // 执行
        Map<String, Object> result = paymentService.createPayment("WECHAT", "ORD100", 199.00, "镜架", "openid_xxx");

        // 验证
        assertTrue((Boolean) result.get("success"));
        assertEquals("wx_prepay_abc123", result.get("prepayId"));

        // 验证 JSAPI 调起参数完整
        assertNotNull(result.get("appId"));
        assertNotNull(result.get("timeStamp"));
        assertNotNull(result.get("nonceStr"));
        assertNotNull(result.get("package"));
        assertEquals("HMAC-SHA256", result.get("signType"));
        assertNotNull(result.get("paySign"));

        // 验证 HTTP 请求被发送
        verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any());
    }

    @Test
    void testWechatPayHandlesApiError() throws Exception {
        paymentService.configWechat("mch123", "apiV3Key_abc123", "wxAppId", "https://example.com");

        @SuppressWarnings("unchecked")
        HttpResponse<String> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(400);
        when(mockResponse.body()).thenReturn("{\"code\":\"PARAM_ERROR\",\"message\":\"invalid parameter\"}");
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        Map<String, Object> result = paymentService.createPayment("WECHAT", "ORD200", 99.00, "test", "openid");

        assertFalse((Boolean) result.get("success"));
        assertNotNull(result.get("error"));
    }

    @Test
    void testWechatPayHandlesTimeout() throws Exception {
        paymentService.configWechat("mch123", "apiV3Key_abc123", "wxAppId", "https://example.com");

        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new java.net.http.HttpTimeoutException("timeout"));

        Map<String, Object> result = paymentService.createPayment("WECHAT", "ORD300", 99.00, "test", "openid");

        assertFalse((Boolean) result.get("success"));
        assertTrue(((String) result.get("error")).contains("超时") || ((String) result.get("error")).contains("timeout")
                || ((String) result.get("error")).contains("异常"));
    }

    // ════════════════════════════════════════════════════════════════
    // 支付宝模式（mock HTTP）
    // ════════════════════════════════════════════════════════════════

    @Test
    void testAlipayCallsGatewayAndReturnsQrCode() throws Exception {
        paymentService.configAlipay("aliApp123", "aliPrivateKey_xxx", "aliPublicKey_yyy", "https://example.com");

        @SuppressWarnings("unchecked")
        HttpResponse<String> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(
                "{\"alipay_trade_precreate_response\":{\"code\":\"10000\",\"qr_code\":\"https://qr.alipay.com/abc123\"},\"sign\":\"mock_sign\"}");
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        Map<String, Object> result = paymentService.createPayment("ALIPAY", "ORD400", 299.00, "镜片", null);

        assertTrue((Boolean) result.get("success"));
        assertEquals("https://qr.alipay.com/abc123", result.get("qrCode"));
        verify(mockHttpClient, times(1)).send(any(HttpRequest.class), any());
    }

    @Test
    void testAlipayHandlesBusinessError() throws Exception {
        paymentService.configAlipay("aliApp123", "aliPrivateKey_xxx", "aliPublicKey_yyy", "https://example.com");

        @SuppressWarnings("unchecked")
        HttpResponse<String> mockResponse = mock(HttpResponse.class);
        when(mockResponse.statusCode()).thenReturn(200);
        when(mockResponse.body()).thenReturn(
                "{\"alipay_trade_precreate_response\":{\"code\":\"40004\",\"sub_msg\":\"Business Failed\"},\"sign\":\"mock_sign\"}");
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenReturn(mockResponse);

        Map<String, Object> result = paymentService.createPayment("ALIPAY", "ORD500", 100.00, "test", null);

        assertFalse((Boolean) result.get("success"));
    }
}
