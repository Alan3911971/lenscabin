package com.lenscabin.saas.service;

import com.lenscabin.common.repository.SaasConfigRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VoiceCallService test
 * - SIM mode
 * - Configured / not configured
 * - Single call
 * - Batch call
 * - CallId extract
 */
class VoiceCallServiceTest {

    private VoiceCallService service;

    @BeforeEach
    void setUp() {
        SaasConfigRepository mockRepo = Mockito.mock(SaasConfigRepository.class);
        service = new VoiceCallService(mockRepo);
    }

    // not configured, SIM mode
    @Test
    void testNotConfiguredReturnsSimulated() {
        assertFalse(service.isConfigured());

        Map<String, Object> result = service.callSingle("13800138000", "{\"customer\":\"test\"}", 1);

        assertTrue((Boolean) result.get("success"), "un-configured should return simulated success");
        assertEquals("SIMULATED", result.get("status"));
        assertNotNull(result.get("callId"));
        assertTrue(result.get("callId").toString().startsWith("sim-"));
    }

    // after configure, isConfigured returns true
    @Test
    void testConfiguredReturnsTrue() {
        service.configure("AK", "SK", "TTS_001", "010-12345678");
        assertTrue(service.isConfigured());
    }

    // configure with empty voiceCode
    @Test
    void testConfigureWithEmptyVoiceCode() {
        service.configure("AK", "SK", "", "010-12345678");
        assertFalse(service.isConfigured(), "empty voiceCode => not configured");
    }

    // configure with null
    @Test
    void testConfigureWithNull() {
        service.configure("AK", "SK", null, null);
        assertFalse(service.isConfigured(), "null voiceCode => not configured");
    }

    // all four fields must be filled
    @Test
    void testConfigurePartialFails() {
        service.configure("AK", null, "TTS", "010");
        assertFalse(service.isConfigured(), "null secretKey => not configured");

        service.configure(null, "SK", "TTS", "010");
        assertFalse(service.isConfigured(), "null keyId => not configured");
    }

    // single call SIM mode returns correct structure
    @Test
    void testCallSingleStructure() {
        Map<String, Object> result = service.callSingle("13900001111", "{\"orderNo\":\"LC123\"}", 3);

        assertTrue(result.containsKey("success"));
        assertTrue(result.containsKey("callId"));
        assertTrue(result.containsKey("status"));
        assertTrue(result.containsKey("message"));
    }

    // batch call without configuration
    @Test
    void testCallBatch() {
        List<Map<String, String>> calls = List.of(
                Map.of("phone", "13800000001", "ttsParams", "{\"name\":\"A\"}"),
                Map.of("phone", "13800000002", "ttsParams", "{\"name\":\"B\"}"),
                Map.of("phone", "13800000003", "ttsParams", "{\"name\":\"C\"}")
        );

        List<Map<String, Object>> results = service.callBatch(calls);

        assertEquals(3, results.size());
        for (Map<String, Object> r : results) {
            assertTrue((Boolean) r.get("success"));
            assertEquals("SIMULATED", r.get("status"));
        }
    }

    // batch call with null phone entry
    @Test
    void testCallBatchSkipsNullPhone() {
        List<Map<String, String>> calls = new ArrayList<>();
        calls.add(Map.of("phone", "13800000001", "ttsParams", "{}"));
        calls.add(Map.of("ttsParams", "{}"));  // no phone
        calls.add(Map.of("phone", "13800000003", "ttsParams", "{}"));

        List<Map<String, Object>> results = service.callBatch(calls);

        assertEquals(2, results.size(), "null phone entry should be skipped");
    }

    // extractCallId with valid XML
    @Test
    void testExtractCallId() throws Exception {
        String xml = "<SingleCallByTtsResponse><CallId>12345678</CallId></SingleCallByTtsResponse>";

        java.lang.reflect.Method method = VoiceCallService.class.getDeclaredMethod("extractCallId", String.class);
        method.setAccessible(true);
        String callId = (String) method.invoke(service, xml);

        assertEquals("12345678", callId);
    }

    // extractCallId with malformed XML
    @Test
    void testExtractCallIdMalformed() throws Exception {
        java.lang.reflect.Method method = VoiceCallService.class.getDeclaredMethod("extractCallId", String.class);
        method.setAccessible(true);

        String callId = (String) method.invoke(service, "garbage");
        assertNotNull(callId);
        assertTrue(callId.startsWith("call-"));
    }

    // empty batch returns empty list
    @Test
    void testCallBatchEmpty() {
        List<Map<String, String>> calls = Collections.emptyList();
        List<Map<String, Object>> results = service.callBatch(calls);
        assertTrue(results.isEmpty());
    }
}
