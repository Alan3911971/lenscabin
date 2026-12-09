package com.lenscabin.api.service;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import org.junit.jupiter.api.Test;

import java.lang.reflect.InvocationHandler;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.Map;
import java.util.Optional;

import static org.junit.jupiter.api.Assertions.*;

/**
 * KioskSessionService 单元测试（无 Spring 依赖，纯内存）
 * - 创建会话 -> WAITING
 * - 确认登录 -> CONFIRMED + 用户信息
 * - 不存在/未知 id -> EXPIRED
 */
class KioskSessionServiceTest {

    /** 反射代理的 UserRepository mock：findByOpenid 返回空，save 返回带 id 的 User */
    private static UserRepository mockRepo() {
        InvocationHandler h = new InvocationHandler() {
            @Override
            public Object invoke(Object proxy, Method method, Object[] args) {
                if (method.getName().equals("findByOpenid")) return Optional.empty();
                if (method.getName().equals("save")) {
                    User u = (User) args[0];
                    if (u.getId() == null) u.setId(9001L);
                    return u;
                }
                Class<?> rt = method.getReturnType();
                if (rt.equals(boolean.class)) return false;
                if (rt.equals(int.class)) return 0;
                if (rt.equals(long.class)) return 0L;
                if (rt.equals(Optional.class)) return Optional.empty();
                return null;
            }
        };
        return (UserRepository) Proxy.newProxyInstance(
                UserRepository.class.getClassLoader(),
                new Class<?>[]{UserRepository.class}, h);
    }

    @Test
    void createSession_shouldReturnWaiting() {
        KioskSessionService svc = new KioskSessionService(mockRepo());
        String id = svc.createSession(1L);
        assertNotNull(id);
        // sessionId 契约=16 位（KioskSessionService.createSession：UUID 去横线后截前 16，
        // 满足小程序码 scene ≤32 字符 "kiosk:"+16=22）；旧断言 32 是 userToken 的长度，已过时。
        assertEquals(16, id.length());
        Map<String, Object> snap = svc.getSnapshot(id);
        assertEquals("WAITING", snap.get("status"));
    }

    @Test
    void confirm_shouldReturnConfirmedWithUser() {
        KioskSessionService svc = new KioskSessionService(mockRepo());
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
        assertEquals(9001L, user.get("id"));
    }

    @Test
    void getSnapshot_unknownId_shouldReturnExpired() {
        KioskSessionService svc = new KioskSessionService(mockRepo());
        Map<String, Object> snap = svc.getSnapshot("no-such-session");
        assertEquals("EXPIRED", snap.get("status"));
    }

    @Test
    void confirm_unknownId_shouldReturnFalse() {
        KioskSessionService svc = new KioskSessionService(mockRepo());
        assertFalse(svc.confirm("no-such-session", "o1", 1L, "n", "a"));
    }

    @Test
    void confirmWaiting_shouldTransition() {
        KioskSessionService svc = new KioskSessionService(mockRepo());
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
