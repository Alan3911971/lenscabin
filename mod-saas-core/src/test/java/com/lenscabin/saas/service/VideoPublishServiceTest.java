package com.lenscabin.saas.service;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

import java.util.*;

import static org.junit.jupiter.api.Assertions.*;

/**
 * VideoPublishService test
 * - publish to 4 platforms
 * - publishAll
 * - checkStatus
 * - getAuthUrls
 * - invalid platform
 * - empty tokens
 */
class VideoPublishServiceTest {

    private VideoPublishService service;

    @BeforeEach
    void setUp() {
        service = new VideoPublishService();
    }

    // publish to DOUYIN
    @Test
    void testPublishDouyin() {
        Map<String, Object> result = service.publish("DOUYIN", "spring sale", "https://cdn.lc/v1.mp4",
                List.of("glasses", "new"), "token-dy");

        assertTrue((Boolean) result.get("success"));
        assertEquals("DOUYIN", result.get("platform"));
        assertEquals("SIMULATED", result.get("status"));
        assertNotNull(result.get("postId"));
        assertTrue(result.get("postId").toString().startsWith("dy-"));
        assertNotNull(result.get("postUrl"));
    }

    // publish to KUAISHOU
    @Test
    void testPublishKuaishou() {
        Map<String, Object> result = service.publish("KUAISHOU", "titanium frame", "https://cdn.lc/v2.mp4",
                List.of("metal"), "token-ks");

        assertTrue((Boolean) result.get("success"));
        assertEquals("KUAISHOU", result.get("platform"));
        assertEquals("SIMULATED", result.get("status"));
        assertTrue(result.get("postId").toString().startsWith("ks-"));
    }

    // publish to RED
    @Test
    void testPublishRed() {
        Map<String, Object> result = service.publish("RED", "fashion", "https://cdn.lc/v3.mp4",
                List.of("style"), "token-red");

        assertTrue((Boolean) result.get("success"));
        assertEquals("RED", result.get("platform"));
        assertEquals("SIMULATED", result.get("status"));
        assertTrue(result.get("postId").toString().startsWith("red-"));
    }

    // publish to BILIBILI
    @Test
    void testPublishBilibili() {
        Map<String, Object> result = service.publish("BILIBILI", "review", "https://cdn.lc/v4.mp4",
                List.of("tech"), "token-bili");

        assertTrue((Boolean) result.get("success"));
        assertEquals("BILIBILI", result.get("platform"));
        assertEquals("SIMULATED", result.get("status"));
        assertTrue(result.get("postId").toString().startsWith("bv-"));
        assertNotNull(result.get("postUrl"));
    }

    // invalid platform
    @Test
    void testPublishUnknownPlatform() {
        Map<String, Object> result = service.publish("FACEBOOK", "test", "url",
                List.of(), "token");

        assertFalse((Boolean) result.get("success"));
        assertNotNull(result.get("error"));
    }

    // publishAll
    @Test
    void testPublishAll() {
        Map<String, String> tokens = Map.of(
                "DOUYIN", "t1",
                "KUAISHOU", "t2",
                "RED", "t3",
                "BILIBILI", "t4"
        );

        List<Map<String, Object>> results = service.publishAll("multi platform", "url",
                List.of("all"), tokens);

        assertEquals(4, results.size());
        for (Map<String, Object> r : results) {
            assertTrue((Boolean) r.get("success"));
            assertEquals("SIMULATED", r.get("status"));
        }
    }

    // publishAll with some empty tokens
    @Test
    void testPublishAllSkipsEmptyToken() {
        Map<String, String> tokens = new LinkedHashMap<>();
        tokens.put("DOUYIN", "t1");
        tokens.put("KUAISHOU", "");   // empty
        tokens.put("RED", null);       // null
        tokens.put("BILIBILI", "t4");

        List<Map<String, Object>> results = service.publishAll("selective", "url",
                List.of("all"), tokens);

        assertEquals(2, results.size(), "empty/null token platforms should be skipped");
    }

    // publishAll with empty tokens map
    @Test
    void testPublishAllEmptyTokens() {
        List<Map<String, Object>> results = service.publishAll("none", "url",
                List.of(), Collections.emptyMap());
        assertTrue(results.isEmpty());
    }

    // checkStatus
    @Test
    void testCheckStatus() {
        Map<String, Object> result = service.checkStatus("DOUYIN", "dy-123");

        assertEquals("DOUYIN", result.get("platform"));
        assertEquals("dy-123", result.get("postId"));
        assertEquals("PUBLISHED", result.get("status"));
    }

    // checkStatus for different platform
    @Test
    void testCheckStatusKuaishou() {
        Map<String, Object> result = service.checkStatus("KUAISHOU", "ks-456");

        assertEquals("KUAISHOU", result.get("platform"));
        assertEquals("ks-456", result.get("postId"));
        assertEquals("PUBLISHED", result.get("status"));
    }

    // getAuthUrls
    @Test
    void testGetAuthUrls() {
        Map<String, String> urls = service.getAuthUrls("store-001");

        assertEquals(4, urls.size());
        assertTrue(urls.containsKey("DOUYIN"));
        assertTrue(urls.containsKey("KUAISHOU"));
        assertTrue(urls.containsKey("RED"));
        assertTrue(urls.containsKey("BILIBILI"));
        assertTrue(urls.get("DOUYIN").contains("store-001"));
    }

    // case-insensitive platform names
    @Test
    void testPlatformCaseInsensitive() {
        Map<String, Object> result = service.publish("douyin", "mixed case", "url",
                List.of(), "token");

        assertTrue((Boolean) result.get("success"));
        assertEquals("DOUYIN", result.get("platform"));
    }
}