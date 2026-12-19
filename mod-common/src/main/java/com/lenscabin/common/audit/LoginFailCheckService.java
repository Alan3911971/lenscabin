package com.lenscabin.common.audit;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;

/**
 * 登录失败检查服务
 * - 失败计数（按username + ip）
 * - 自动锁定（连续失败 >= maxRetry 次，锁定 lockMinutes 分钟）
 * - 检查是否被锁定
 *
 * @author Hermes
 * @since 2026-08-03
 */
@Slf4j
@Service
public class LoginFailCheckService {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    private static final int DEFAULT_MAX_RETRY = 5;
    private static final int DEFAULT_LOCK_MINUTES = 30;

    /**
     * 检查账号是否被锁定
     */
    public boolean isLocked(String username, String ip) {
        try {
            String sql = "SELECT MAX(locked_until) FROM lc_login_fail " +
                    "WHERE username = ? AND ip = ? AND locked_until > NOW()";
            java.sql.Timestamp ts = jdbcTemplate.queryForObject(sql, java.sql.Timestamp.class, username, ip);
            return ts != null;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 检查用户名（不限IP）是否被锁定（防同账号多IP轮询）
     */
    public boolean isLockedByUsername(String username) {
        try {
            String sql = "SELECT COUNT(*) FROM lc_login_fail " +
                    "WHERE username = ? AND locked_until > NOW()";
            Integer count = jdbcTemplate.queryForObject(sql, Integer.class, username);
            return count != null && count > 0;
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * 获取剩余锁定时间（分钟）
     */
    public long getLockRemainingMinutes(String username) {
        try {
            String sql = "SELECT TIMESTAMPDIFF(MINUTE, NOW(), MAX(locked_until)) FROM lc_login_fail " +
                    "WHERE username = ? AND locked_until > NOW()";
            Long mins = jdbcTemplate.queryForObject(sql, Long.class, username);
            return mins == null ? 0 : Math.max(mins, 0);
        } catch (Exception e) {
            return 0;
        }
    }

    /**
     * 记录登录失败（同时审计日志 + 失败计数 + 锁定判断）
     *
     * @return 是否已锁定
     */
    public boolean recordFail(String module, String username, String ip) {
        // 1. 写审计日志
        AuditLogger.loginFail(module, username, ip, DEFAULT_MAX_RETRY, DEFAULT_LOCK_MINUTES);
        // 2. 计数 + 可能锁定
        try {
            // UPSERT: 累加失败次数，达到阈值则锁定
            String sql = "INSERT INTO lc_login_fail (create_time,username,ip,fail_count,last_try_time,locked_until) " +
                    "VALUES (?,?,?,1,NOW(),NULL) " +
                    "ON DUPLICATE KEY UPDATE " +
                    "fail_count = IF(last_try_time < DATE_SUB(NOW(), INTERVAL 30 MINUTE), 1, fail_count + 1), " +
                    "last_try_time = NOW(), " +
                    "locked_until = IF(fail_count >= ?, DATE_ADD(NOW(), INTERVAL ? MINUTE), locked_until)";
            jdbcTemplate.update(sql, LocalDateTime.now(), username, ip, DEFAULT_MAX_RETRY, DEFAULT_LOCK_MINUTES);
            // 3. 查询是否已锁
            return isLocked(username, ip);
        } catch (Exception e) {
            log.error("[LoginFailCheck] recordFail失败 {}", e.getMessage());
            return false;
        }
    }

    /**
     * 登录成功后清除失败计数
     */
    public void clearFail(String username, String ip) {
        try {
            String sql = "DELETE FROM lc_login_fail WHERE username = ? AND ip = ?";
            jdbcTemplate.update(sql, username, ip);
        } catch (Exception e) {
            log.warn("[LoginFailCheck] clearFail失败 {}", e.getMessage());
        }
    }
}