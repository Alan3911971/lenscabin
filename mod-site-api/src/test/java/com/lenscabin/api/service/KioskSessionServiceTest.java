package com.lenscabin.api.service;

import org.junit.jupiter.api.Test;

import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

/**
 * KioskSessionService 单元测试（无 Spring 依赖，纯内存）
 * - 创建会话 -> WAITING
 * - 确认登录 -> CONFIRMED + 用户信息
 * - 不存在/未知 id -> EXPIRED
 */
class KioskSessionServiceTest {

    @Test
    void createSession_shouldReturnWaiting() {
        KioskSessionService svc = new KioskSessionService();
        String id = svc.createSession(1L);
        assertNotNull(id);
        assertEquals(32, id.length());
        Map<String, Object> snap = svc.getSnapshot(id);
        assertEquals("WAITING", snap.get("status"));
    }

    @Test
    void confirm_shouldReturnConfirmedWithUser() {
        KioskSessionService svc = new KioskSessionService();
        String id = svc.createSession(2L);
        boolean ok = svc.confirm(id, "openid-abc", 123L, "张三", "https://avatar/1.png");
        assertTrue(ok);
        Map<String, Object> snap = svc.getSnapshot(id);
        assertEquals("CONFIRMED", snap.get("status"));
        @SuppressWarnings("unchecked")
        Map<String, Object> user = (Map<String, Object>) snap.get("user");
        assertNotNull(user);
        assertEquals("张三", user.get("nickname"));
        assertEquals("https://avatar/1.png", user.get("avatar"));
    }

    @Test
    void getSnapshot_unknownId_shouldReturnExpired() {
        KioskSessionService svc = new KioskSessionService();
        Map<String, Object> snap = svc.getSnapshot("no-such-session");
        assertEquals("EXPIRED", snap.get("status"));
    }

    @Test
    void confirm_unknownId_shouldReturnFalse() {
        KioskSessionService svc = new KioskSessionService();
        assertFalse(svc.confirm("no-such-session", "o1", 1L, "n", "a"));
    }

    @Test
    void confirmWaiting_shouldTransition() {
        KioskSessionService svc = new KioskSessionService();
        String id = svc.createSession(5L);
        assertEquals("WAITING", svc.getSnapshot(id).get("status"));
        svc.confirm(id, "o2", 55L, "李四", null);
        assertEquals("CONFIRMED", svc.getSnapshot(id).get("status"));
    }

    @Test
    void confirmPage_shouldReturnPath() {
        assertTrue(KioskSessionService.confirmPage().startsWith("pages/"));
    }
}
