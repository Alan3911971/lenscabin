package com.lenscabin.merchant.config;

import com.lenscabin.common.audit.AuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.servlet.NoHandlerFoundException;
import org.springframework.web.servlet.resource.NoResourceFoundException;
import org.thymeleaf.exceptions.TemplateInputException;
import org.thymeleaf.exceptions.TemplateProcessingException;

import java.util.Map;

/**
 * 商家后台全局异常处理（不暴露堆栈给前端，统一审计）
 *
 * @author Hermes
 * @since 2026-08-03
 * @patch codex-d1 2026-08-04 fix: 子路由 500 误报 -> 404
 */
@RestControllerAdvice
public class MerchantExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(MerchantExceptionHandler.class);


    /**
     * Spring Boot 6 默认对未匹配路径抛 NoResourceFoundException（不再用 NoHandlerFoundException）
     * codex-d1 2026-08-04: 根路径 / 等无路由路径会触发，统一改为 302 -> /merchant/login
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public org.springframework.http.ResponseEntity<java.util.Map<String, Object>> handleNoResource(NoResourceFoundException e, HttpServletRequest req) {
        String uri = req.getRequestURI();
        log.info("[merchant] 静态资源/路由缺失 -> 302 redirect uri={}", uri);
        // 302 -> /merchant/login（让前端自动跳转）
        return org.springframework.http.ResponseEntity.status(302)
                .header("Location", "/merchant/login")
                .body(java.util.Map.of("success", true, "redirect", "/merchant/login"));
    }

    @ExceptionHandler(NoHandlerFoundException.class)
    public ResponseEntity<Map<String, Object>> handleNotFound(NoHandlerFoundException e) {
        log.info("[merchant] 404 uri={}", e.getRequestURL());
        return ResponseEntity.status(404).body(
                Map.of("success", false, "error", "资源不存在"));
    }

    @ExceptionHandler({TemplateInputException.class, TemplateProcessingException.class})
    public ResponseEntity<Map<String, Object>> handleTemplate(Exception e, HttpServletRequest req) {
        log.warn("[merchant] 模板异常 uri={} err={}", req.getRequestURI(), e.getMessage());
        return ResponseEntity.internalServerError().body(
                Map.of("success", false, "error", "页面渲染失败"));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleException(Exception e, HttpServletRequest req) {
        log.error("[merchant] 未捕获异常 uri={}", req.getRequestURI(), e);
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "system.error",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.FAIL, e.getClass().getSimpleName() + ": " + e.getMessage(),
                null, null, null, "uri=" + req.getRequestURI());
        return ResponseEntity.internalServerError().body(
                Map.of("success", false, "error", "服务器内部错误"));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(
                Map.of("success", false, "error", e.getMessage()));
    }

    @ExceptionHandler(SecurityException.class)
    public ResponseEntity<Map<String, Object>> handleSecurity(SecurityException e, HttpServletRequest req) {
        AuditLogger.audit(AuditLogger.Module.MERCHANT, "security.violation",
                MerchantSessionUtils.currentUserId(), MerchantSessionUtils.currentUsername(),
                AuditLogger.Result.FAIL, e.getMessage(), null, null, null, "uri=" + req.getRequestURI());
        return ResponseEntity.status(403).body(
                Map.of("success", false, "error", "权限不足"));
    }

    /**
     * 缺参/参数类型错 -> 400（2026-10-28 补）。
     * 之前落进兜底 Exception 分支被记成 500 + system.error，污染审计日志。
     */
    @ExceptionHandler({
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class
    })
    public ResponseEntity<Map<String, Object>> handleMissingParam(Exception e, HttpServletRequest req) {
        log.info("[merchant] 缺参/参数类型错 -> 400 uri={} err={}", req.getRequestURI(), e.getMessage());
        return ResponseEntity.badRequest().body(
                Map.of("success", false, "error", "缺少必填参数或参数格式错误"));
    }
}