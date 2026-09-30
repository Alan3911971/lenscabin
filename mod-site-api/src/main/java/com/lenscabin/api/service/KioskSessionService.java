package com.lenscabin.api.service;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

/**
 * 试戴机扫码登录会话（单机内存实现，5 分钟过期）
 * <p>项目无 Redis 依赖，使用 ConcurrentHashMap + 后台定时清理（不依赖 @EnableScheduling）。</p>
 * <p>状态流转: WAITING -&gt; CONFIRMED -&gt; (5min) EXPIRED</p>
 *
 * @author reasonix
 * @since 2026-08-16
 */
@Service
public class KioskSessionService {

    private static final Logger log = LoggerFactory.getLogger(KioskSessionService.class);

    /** 会话有效期：5 分钟 */
    private static final long EXPIRE_MS = 5 * 60 * 1000L;

    /** 小程序确认页路径（小程序端需提供该页面，如实际路径不同请同步修改） */
    private static final String PAGE_CONFIRM = "pages/kiosk-confirm/index";

    private final Map<String, Entry> sessions = new ConcurrentHashMap<>();

    private final ScheduledExecutorService cleaner = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "kiosk-session-cleaner");
        t.setDaemon(true);
        return t;
    });

    public KioskSessionService() {
        cleaner.scheduleWithFixedDelay(this::cleanup, 60, 60, TimeUnit.SECONDS);
    }

    /** 创建会话（WAITING），返回短 sessionId（16 位，满足小程序码 scene≤32 字符限制："kiosk:"+16=22 字符） */
    public String createSession(Long storeId) {
        String id = UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        sessions.put(id, new Entry(storeId, "WAITING", null, null, null, null, System.currentTimeMillis()));
        return id;
    }

    /**
     * 获取会话快照；不存在或已过期返回 EXPIRED
     * 返回结构: {status: WAITING|CONFIRMED|EXPIRED, user?: {nickname, avatar}, userToken?: string}
     */
    public Map<String, Object> getSnapshot(String id) {
        Entry e = sessions.get(id);
        if (e == null) return statusOnly("EXPIRED");
        if (System.currentTimeMillis() - e.createdAt > EXPIRE_MS) {
            sessions.remove(id);
            return statusOnly("EXPIRED");
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", e.status);
        if ("CONFIRMED".equals(e.status)) {
            Map<String, Object> user = new LinkedHashMap<>();
            user.put("nickname", e.nickname);
            user.put("avatar", e.avatar);
            r.put("user", user);
            r.put("userToken", e.userToken);
        }
        return r;
    }

    /** 获取会话所属门店；会话不存在或已过期返回 null */
    public Long getStoreId(String id) {
        Entry e = sessions.get(id);
        if (e == null) return null;
        if (System.currentTimeMillis() - e.createdAt > EXPIRE_MS) {
            sessions.remove(id);
            return null;
        }
        return e.storeId;
    }

    /**
     * 小程序端确认登录；成功返回 true，会话不存在/已过期返回 false
     * 确认时自动生成用户 token（userToken），试戴机页面登录态使用
     */
    public boolean confirm(String id, String openid, Long userId, String nickname, String avatar) {
        Entry e = sessions.get(id);
        if (e == null) return false;
        if (System.currentTimeMillis() - e.createdAt > EXPIRE_MS) {
            sessions.remove(id);
            return false;
        }
        e.status = "CONFIRMED";
        e.openid = openid;
        e.userId = userId;
        e.nickname = nickname;
        e.avatar = avatar;
        if (e.userToken == null) {
            e.userToken = UUID.randomUUID().toString().replace("-", "");
        }
        return true;
    }

    /** 小程序确认页路径 */
    public static String confirmPage() {
        return PAGE_CONFIRM;
    }

    private Map<String, Object> statusOnly(String status) {
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("status", status);
        return r;
    }

    /** 定时清理过期会话 */
    private void cleanup() {
        long now = System.currentTimeMillis();
        sessions.entrySet().removeIf(en -> now - en.getValue().createdAt > EXPIRE_MS);
        if (!sessions.isEmpty()) {
            log.debug("[KioskSession] cleanup, active={}", sessions.size());
        }
    }

    static class Entry {
        final Long storeId;
        volatile String status;
        volatile String openid;
        volatile Long userId;
        volatile String nickname;
        volatile String avatar;
        volatile String userToken;
        final long createdAt;

        Entry(Long storeId, String status, String openid, Long userId,
              String nickname, String avatar, long createdAt) {
            this.storeId = storeId;
            this.status = status;
            this.openid = openid;
            this.userId = userId;
            this.nickname = nickname;
            this.avatar = avatar;
            this.createdAt = createdAt;
        }
    }
}
