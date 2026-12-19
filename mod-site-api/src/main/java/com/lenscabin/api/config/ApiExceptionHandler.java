package com.lenscabin.api.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.context.request.WebRequest;
import org.springframework.web.servlet.mvc.method.annotation.ResponseEntityExceptionHandler;

import java.util.Map;

/**
 * API模块全局异常处理
 * 避免异常泄露给前端，统一返回 {success, error} 格式
 *
 * <p><b>2026-11-04 从生产 jar 取回（坑 #204）</b>：生产 `mod-site-api.jar`（sha `17f049ef…`）里的版本
 * {@code extends ResponseEntityExceptionHandler} 并覆写 {@link #handleExceptionInternal}，
 * 把 Spring MVC <b>内置</b>异常（405 方法不支持、415 媒体类型、400 参数校验等）也统一成
 * JSON {@code {success:false,error:…}}，而不是默认的 ProblemDetail / HTML 错误页。
 * git 里的版本没有这段，照 git 发版会让这些响应体退化。</p>
 *
 * <p>同时修掉一个隐患：{@code IllegalArgumentException#getMessage()} 可能为 null，
 * 而 {@code Map.of} 不接受 null 值（会抛 NPE），故补 {@link #CLIENT_ERROR_MSG} 兜底——
 * 生产字节码里本就是 ifnonnull 分支，此处还原同一语义。</p>
 */
@RestControllerAdvice
public class ApiExceptionHandler extends ResponseEntityExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(ApiExceptionHandler.class);

    private static final String CLIENT_ERROR_MSG = "请求不合法";

    /**
     * 统一 Spring MVC 内置异常的响应体：5xx 记 error 日志、4xx 记 debug 日志，
     * 两者都保留原状态码，只把响应体规范成 {success:false,error}。
     */
    @Override
    protected ResponseEntity<Object> handleExceptionInternal(Exception ex, Object body, HttpHeaders headers,
                                                             HttpStatusCode statusCode, WebRequest request) {
        if (statusCode.is5xxServerError()) {
            log.error("API未捕获异常 status={}", statusCode.value(), ex);
            return new ResponseEntity<>(Map.of("success", false, "error", "服务器内部错误"), headers, statusCode);
        }
        log.debug("客户端请求错误 status={} ex={}", statusCode.value(), ex.getClass().getSimpleName());
        return new ResponseEntity<>(Map.of("success", false, "error", CLIENT_ERROR_MSG), headers, statusCode);
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> handleBadRequest(IllegalArgumentException e) {
        return ResponseEntity.badRequest().body(
                Map.of("success", false, "error", e.getMessage() != null ? e.getMessage() : CLIENT_ERROR_MSG));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<Map<String, Object>> handleException(Exception e) {
        log.error("API未捕获异常", e);
        return ResponseEntity.internalServerError().body(
                Map.of("success", false, "error", "服务器内部错误"));
    }
}
