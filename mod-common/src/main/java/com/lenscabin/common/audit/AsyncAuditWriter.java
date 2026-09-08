package com.lenscabin.common.audit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import java.time.LocalDateTime;

/**
 * 审计日志异步落盘器
 * - 用 @Async 异步写入，避免阻塞业务
 * - 失败不影响业务（独立 try/catch）
 *
 * @author Hermes
 * @since 2026-08-03
 */
@Slf4j
@Component
public class AsyncAuditWriter {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Value("${audit.db-write-enabled:true}")
    private boolean dbWriteEnabled;

    private static AsyncAuditWriter INSTANCE;

    @PostConstruct
    public void init() {
        INSTANCE = this;
    }

    /**
     * 静态入口：写审计日志
     */
    @Async
    public static void write(String module, String action, Long userId, String username,
                             String ip, String resourceType, String resourceId,
                             String result, String reason, String ua,
                             Integer durationMs, String extra) {
        if (INSTANCE == null || !INSTANCE.dbWriteEnabled) return;
        try {
            String sql = "INSERT INTO lc_audit_log " +
                    "(create_time,user_id,username,ip,module,action,resource_type,resource_id," +
                    "result,reason,user_agent,duration_ms,extra_json) " +
                    "VALUES (?,?,?,?,?,?,?,?,?,?,?,?,?)";
            INSTANCE.jdbcTemplate.update(sql,
                    LocalDateTime.now(), userId, username, ip, module, action,
                    resourceType, resourceId, result, reason, ua, durationMs, extra);
        } catch (Exception e) {
            // 不抛出，避免影响业务；只记录
            log.error("[AuditWriter] DB写失败 module={} action={} err={}", module, action, e.getMessage());
        }
    }

    /**
     * 登录失败累计 + 自动锁定
     */
    @Async
    public static void loginFail(String module, String username, String ip,
                                 int maxRetry, int lockMinutes) {
        if (INSTANCE == null) return;
        try {
            String sql = "INSERT INTO lc_login_fail (create_time,username,ip,fail_count,last_try_time) " +
                    "VALUES (?,?,?,1,NOW()) " +
                    "ON DUPLICATE KEY UPDATE " +
                    "fail_count = fail_count + 1, last_try_time = NOW(), " +
                    "locked_until = IF(fail_count + 1 >= ?, DATE_ADD(NOW(), INTERVAL ? MINUTE), locked_until)";
            INSTANCE.jdbcTemplate.update(sql, LocalDateTime.now(), username, ip, maxRetry, lockMinutes);
        } catch (Exception e) {
            log.error("[AuditWriter] loginFail记录失败 {}", e.getMessage());
        }
    }
}