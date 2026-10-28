package com.lenscabin.admin.controller;

import com.lenscabin.admin.service.agentp.AgentPacketService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Agent 平台 · 控制面收包端点（用量包上行）。
 *
 * 路径设计：/agentp/api/v1/usage/packets
 *   - 数据面 syncer 写死 POST {control_url}/api/v1/usage/packets；
 *   - nginx 的 /api/ 已被占用（→ 8081 site-api），不能撞；
 *   - 所以控制面 URL 约定为 https://lenscabin.com/agentp/api
 *     （nginx: location /agentp/ → 127.0.0.1:8089），Java 侧带前缀承接。
 *   - 该路径不在 /admin/** 之内，AdminAuthInterceptor 不拦 —— 本就无 session，
 *     认证 = Ed25519 验签 + ap_tenant 白名单（缺一即拒）。
 *
 * 响应语义（规范 01 §5.3，数据面 syncer 按此分支）：
 *   201 APPLIED / 200 ALREADY_APPLIED / 409 SEQ_GAP|PACKET_SHA_MISMATCH
 *   401 PACKET_BAD_SIGNATURE / 404 TENANT_UNKNOWN / 400 BAD_REQUEST / 413 PACKET_TOO_LARGE
 * 错误体统一 { "code": ..., "reason": ... }，数据面 TERMINAL_ERROR_CODES 会原样记录。
 */
@RestController
@RequestMapping("/agentp/api/v1")
public class AgentPacketController {

    private final AgentPacketService service;

    public AgentPacketController(AgentPacketService service) {
        this.service = service;
    }

    @PostMapping("/usage/packets")
    public ResponseEntity<Map<String, Object>> receive(
            @RequestBody Map<String, Object> wire,
            // 大小预判用 Content-Length 头（不依赖 servlet API；chunked 请求拿不到时
            // 为 null，交给 nginx client_max_body_size 兜底）
            @RequestHeader(value = "Content-Length", required = false) Long declared) {
        if (declared != null && declared > AgentPacketService.MAX_PACKET_BYTES) {
            return reject(413, "PACKET_TOO_LARGE",
                    "Content-Length " + declared + " 超过上限 " + AgentPacketService.MAX_PACKET_BYTES);
        }
        Map<String, Object> out = new LinkedHashMap<>();
        try {
            out.putAll(service.apply(wire, null));
            int code = "APPLIED".equals(out.get("status")) ? 201 : 200;
            return ResponseEntity.status(code).body(out);
        } catch (AgentPacketService.PacketReject e) {
            return reject(e.httpStatus, e.code, e.getMessage());
        }
    }

    private static ResponseEntity<Map<String, Object>> reject(int status, String code, String reason) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("code", code);
        body.put("reason", reason);
        return ResponseEntity.status(status).body(body);
    }

    /** PacketReject 走不到的极端情况（如 payload 非法结构抛 IllegalArgumentException）：500 前兜一层。 */
    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<Map<String, Object>> badPayload(IllegalArgumentException e) {
        return reject(HttpStatus.BAD_REQUEST.value(), "BAD_REQUEST", e.getMessage());
    }
}
