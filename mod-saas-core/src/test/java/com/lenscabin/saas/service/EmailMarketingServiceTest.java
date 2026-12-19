package com.lenscabin.saas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import java.util.Arrays;
import java.util.List;
import static org.junit.jupiter.api.Assertions.*;

/**
 * EmailMarketingService 单元测试
 * - 默认未配置SMTP，自动走模拟发送路径
 * - 验证批量发送/异步发送/结果统计
 */
class EmailMarketingServiceTest {

    private EmailMarketingService service;

    @BeforeEach
    void setUp() {
        service = new EmailMarketingService();
    }

    @Test
    void sendBatch_whenNotConfigured_shouldSimulateAll() {
        List<String> emails = Arrays.asList("a@test.com", "b@test.com", "c@test.com");
        EmailMarketingService.EmailResult result = service.sendBatch(emails, "Test Subject", "<p>Hello</p>");

        assertNotNull(result);
        assertEquals(3, result.getTotal(), "总数应为3");
        assertEquals(3, result.getSuccess(), "模拟模式应全部成功");
        assertTrue(result.allSent(), "模拟模式应全部发送成功");
        assertTrue(result.getErrors().isEmpty(), "模拟模式无错误");
    }

    @Test
    void sendBatch_withEmptyList_shouldSucceed() {
        EmailMarketingService.EmailResult result = service.sendBatch(
                List.of(), "Subject", "<p>Body</p>");

        assertNotNull(result);
        assertEquals(0, result.getTotal());
        assertEquals(0, result.getSuccess());
        assertTrue(result.allSent());
    }

    @Test
    void sendBatch_withSingleEmail_shouldSucceed() {
        EmailMarketingService.EmailResult result = service.sendBatch(
                List.of("user@example.com"), "Welcome", "<h1>Hi</h1>");

        assertEquals(1, result.getTotal());
        assertEquals(1, result.getSuccess());
        assertTrue(result.allSent());
    }

    @Test
    void sendBatch_withNullHtml_shouldNotThrow() {
        assertDoesNotThrow(() -> {
            EmailMarketingService.EmailResult result = service.sendBatch(
                    List.of("a@test.com"), "Subject", null);
            assertEquals(1, result.getTotal());
            assertEquals(1, result.getSuccess());
        });
    }

    @Test
    void sendBatch_withChineseContent_shouldNotThrow() {
        EmailMarketingService.EmailResult result = service.sendBatch(
                List.of("user@lenscabin.com"), "开学季促销", "<p>眼镜全场8折优惠</p>");
        assertEquals(1, result.getSuccess());
        assertTrue(result.allSent());
    }

    @Test
    void sendBatchAsync_shouldReturnCompletedFuture() {
        List<String> emails = List.of("async@test.com");
        EmailMarketingService.EmailResult result = service.sendBatchAsync(emails, "Async", "<p>Test</p>").join();

        assertNotNull(result);
        assertEquals(1, result.getTotal());
        assertEquals(1, result.getSuccess());
    }

    @Test
    void isConfigured_whenDefault_shouldReturnFalse() {
        assertFalse(service.isConfigured(), "默认SMTP未配置时应返回false");
    }

    @Test
    void isConfigured_afterConfigure_shouldReturnTrue() {
        service.configure("smtp.test.com", 587, "user", "pass", "Test");
        assertTrue(service.isConfigured(), "配置SMTP后应返回true");
    }

    @Test
    void sendBatch_afterConfigureWithEmptyPassword_shouldSimulate() {
        // 即使调用了configure，如果密码为空应该走模拟
        service.configure("smtp.test.com", 587, "user", "", "Test");
        assertFalse(service.isConfigured());

        EmailMarketingService.EmailResult result = service.sendBatch(
                List.of("a@test.com"), "Subject", "<p>Body</p>");
        assertEquals(1, result.getSuccess());
        assertTrue(result.allSent());
    }
}
