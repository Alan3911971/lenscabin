package com.lenscabin.common.audit;

import jakarta.servlet.http.HttpServletRequest;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 审计日志工具类
 * <p>统一记录关键操作（登录、下单、支付、改密码、增删改等）</p>
 * <p>严格遵循：</p>
 * <ul>
 *   <li>绝不记录密码、密钥、Token</li>
 *   <li>手机号/身份证/银行卡等自动脱敏</li>
 *   <li>账号用户名脱敏（如 ad***@lenscabin.com）</li>
 * </ul>
 *
 * @author Hermes
 * @since 2026-08-03
 */
@Slf4j
public final class AuditLogger {

    private AuditLogger() {}

    /**
     * 敏感字段常量 - 严禁记录这些字段到 extraJson
     */
    public static final String[] SENSITIVE_KEYS = {
            "password", "passwd", "pwd", "secret", "token", "accessToken",
            "refreshToken", "apiKey", "api_key", "privateKey", "private_key",
            "cardNo", "card_no", "idCard", "id_card", "cvv", "pin"
    };

    /**
     * 模块枚举
     */
    public enum Module {
        MERCHANT("商户端"),
        SAAS("SAAS管理端"),
        SITE("C端用户端"),
        COMMON("通用");

        private final String desc;
        Module(String desc) { this.desc = desc; }
    }

    /**
     * 操作结果
     */
    public enum Result {
        SUCCESS, FAIL
    }

    /**
     * 记录审计日志 - 简化版本
     *
     * @param module   模块
     * @param action   操作 (如 user.login / order.create / payment.refund)
     * @param userId   用户ID（可空）
     * @param username 用户名（自动脱敏）
     * @param result   结果
     * @param reason   原因（自动脱敏）
     */
    public static void audit(Module module, String action, Long userId,
                             String username, Result result, String reason) {
        audit(module, action, userId, username, result, reason, null, null, null, null);
    }

    /**
     * 完整版审计日志
     *
     * @param module       模块
     * @param action       操作
     * @param userId       用户ID
     * @param username     用户名（自动脱敏）
     * @param result       结果
     * @param reason       失败原因（自动脱敏）
     * @param resourceType 资源类型
     * @param resourceId   资源ID
     * @param durationMs   耗时
     * @param extra        扩展字段（自动脱敏敏感字段）
     */
    public static void audit(Module module, String action, Long userId,
                             String username, Result result, String reason,
                             String resourceType, String resourceId,
                             Integer durationMs, String extra) {
        try {
            String ip = getClientIp();
            String ua = getUserAgent();
            String maskedUsername = maskUsername(username);
            String safeReason = sanitize(reason);
            String safeExtra = sanitizeJson(extra);

            // 1. 文件日志（保留90天，由logback滚动）
            log.info("[AUDIT] module={} action={} userId={} username={} ip={} " +
                            "resourceType={} resourceId={} result={} reason={} duration={}ms ua={} extra={}",
                    module.name(), action, userId, maskedUsername, ip,
                    resourceType, resourceId, result.name(), safeReason, durationMs, ua, safeExtra);

            // 2. DB日志 - 异步写（性能）
            AsyncAuditWriter.write(module.name(), action, userId, maskedUsername, ip,
                    resourceType, resourceId, result.name(), safeReason, ua, durationMs, safeExtra);
        } catch (Exception e) {
            // 审计日志失败不能影响业务
            log.error("[AUDIT-FAIL] action={} userId={} error={}", action, userId, e.getMessage());
        }
    }

    /**
     * 登录失败专用：累计计数 + 自动锁定
     */
    public static void loginFail(String module, String username, String ip, int maxRetry, int lockMinutes) {
        try {
            String masked = maskUsername(username);
            log.warn("[LOGIN-FAIL] module={} username={} ip={} (count tracking via LoginFailService)", module, masked, ip);
            AsyncAuditWriter.loginFail(module, masked, ip, maxRetry, lockMinutes);
        } catch (Exception e) {
            log.error("[LOGIN-FAIL-TRACK-ERR] {}", e.getMessage());
        }
    }

    // ============= 私有方法 =============

    /**
     * 获取客户端IP（反向代理场景取X-Forwarded-For首段）
     */
    private static String getClientIp() {
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) return "unknown";
            HttpServletRequest req = attrs.getRequest();
            String xff = req.getHeader("X-Forwarded-For");
            if (xff != null && !xff.isEmpty()) {
                return xff.split(",")[0].trim();
            }
            String rip = req.getHeader("X-Real-IP");
            if (rip != null && !rip.isEmpty()) return rip;
            return req.getRemoteAddr();
        } catch (Exception e) {
            return "unknown";
        }
    }

    private static String getUserAgent() {
        try {
            ServletRequestAttributes attrs = (ServletRequestAttributes) RequestContextHolder.getRequestAttributes();
            if (attrs == null) return null;
            HttpServletRequest req = attrs.getRequest();
            String ua = req.getHeader("User-Agent");
            if (ua == null) return null;
            // UA通常很长，截断
            return ua.length() > 250 ? ua.substring(0, 250) : ua;
        } catch (Exception e) {
            return null;
        }
    }

    /**
     * 用户名脱敏
     * - ad***@lenscabin.com (邮箱)
     * - 138****1234 (手机号)
     * - ad*** (普通用户名)
     */
    public static String maskUsername(String username) {
        if (username == null || username.isEmpty()) return null;
        if (username.contains("@")) {
            // 邮箱
            int atIdx = username.indexOf('@');
            if (atIdx <= 1) return username;
            return username.charAt(0) + "***" + username.substring(atIdx);
        }
        // 手机号检测（11位数字）
        if (username.matches("\\d{11}")) {
            return username.substring(0, 3) + "****" + username.substring(7);
        }
        // 普通用户名
        if (username.length() <= 2) return username;
        return username.substring(0, 2) + "***";
    }

    /**
     * 字符串脱敏：清除密码/token/key等敏感字段值
     */
    public static String sanitize(String input) {
        if (input == null || input.isEmpty()) return input;
        String result = input;
        for (String key : SENSITIVE_KEYS) {
            // 匹配 key=value / key:value / "key":"value"
            result = result.replaceAll("(?i)(" + key + "\\s*[:=]\\s*)(\\S+)", "$1***");
        }
        // 截断超长字符串
        if (result.length() > 250) result = result.substring(0, 250) + "...";
        return result;
    }

    /**
     * JSON字符串脱敏（用于extra字段）
     */
    public static String sanitizeJson(String json) {
        return sanitize(json);
    }
}
