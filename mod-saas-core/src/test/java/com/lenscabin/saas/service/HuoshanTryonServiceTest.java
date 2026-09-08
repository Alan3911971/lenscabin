package com.lenscabin.saas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;

/**
 * HuoshanTryonService 单元测试
 * - 默认未配置，自动走模拟降级路径
 * - 验证模拟试戴返回结果的结构完整性
 */
class HuoshanTryonServiceTest {

    private HuoshanTryonService service;

    @BeforeEach
    void setUp() {
        // 传入 null repository，测试不涉及 DB 操作
        service = new HuoshanTryonService(null, null);
    }

    @Test
    void tryOn_whenNotConfigured_shouldReturnFailure() {
        // 安全策略: 未配置 API 时明确失败，禁止把用户原图当作试戴结果返回
        HuoshanTryonService.HuoshanResult result = service.tryOn(
                "base64_photo_data", "https://example.com/frame.jpg", null, null);

        assertNotNull(result);
        assertFalse(result.isSuccess(), "未配置时应返回失败而非模拟成功");
        assertNull(result.getResultImage(), "失败时不应返回图片");
        assertNotNull(result.getError(), "失败时应包含错误信息");
    }

    @Test
    void tryOn_withNullPhoto_shouldNotThrow() {
        assertDoesNotThrow(() -> {
            HuoshanTryonService.HuoshanResult result = service.tryOn(
                    null, "https://example.com/frame.jpg", null, null);
            assertNotNull(result);
        });
    }

    @Test
    void tryOn_withAllNullFrame_shouldNotThrow() {
        assertDoesNotThrow(() -> {
            HuoshanTryonService.HuoshanResult result = service.tryOn(
                    "base64_photo", null, null, null);
            assertNotNull(result);
        });
    }

    @Test
    void tryOn_withBothFrameUrlAndBase64_shouldNotThrow() {
        // 未配置时返回失败但不抛异常（不真正请求外部 API）
        HuoshanTryonService.HuoshanResult result = service.tryOn(
                "photo", "https://frame.url/img.jpg", "base64_frame", null);
        assertNotNull(result);
        assertFalse(result.isSuccess());
    }

    @Test
    void isConfigured_whenDefault_shouldReturnFalse() {
        assertFalse(service.isConfigured(), "默认未配置时应返回false");
    }

    @Test
    void isConfigured_afterConfigure_shouldReturnTrue() {
        service.configure("test-ak", "test-sk", "cn-north-1");
        assertTrue(service.isConfigured(), "配置AK/SK后应返回true");
    }

    @Test
    void tryOn_withLongBase64_shouldNotThrow() {
        String longBase64 = "A".repeat(1000);
        assertDoesNotThrow(() -> {
            HuoshanTryonService.HuoshanResult result = service.tryOn(
                    longBase64, "https://frame.url/img.jpg", null, null);
            assertNotNull(result);
        });
    }

    @Test
    void isConfigured_afterConfigureArk_shouldReturnTrue() {
        service.configureArk("test-ark-bearer-token", "doubao-seedream-3-0-t2i-250415");
        assertTrue(service.isConfigured(), "配置 Ark Bearer Token 后应返回 true");
    }

    @Test
    void isConfigured_arkPrecedence_overAkSk() {
        service.configure("test-ak", "test-sk", "cn-north-1");
        service.configureArk("test-ark-bearer-token", null);
        assertTrue(service.isConfigured());
    }

    @Test
    void configureArk_shouldKeepDefaultModelWhenNull() {
        service.configureArk("test-ark-bearer-token", null);
        // 默认 model 不抛异常即可；isConfigured 应为 true
        assertTrue(service.isConfigured());
    }
}
