package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatMiniProgramService;
import com.lenscabin.api.service.WechatMpService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 微信对接 Controller
 *
 * 小程序登录（真实 jscode2session）、模板消息、客服消息
 * 门店ID 通过请求参数传递，默认为 1
 */
@RestController
@RequestMapping("/api/v1/wechat")
public class ApiWechatController {

    private final WechatMiniProgramService miniProgramService;
    private final WechatMpService mpService;

    public ApiWechatController(WechatMiniProgramService miniProgramService,
                               WechatMpService mpService) {
        this.miniProgramService = miniProgramService;
        this.mpService = mpService;
    }

    /**
     * 小程序登录 — 用 code 换取 openid/sessionKey
     * POST /api/v1/wechat/mini-login
     * { "code": "xxx", "storeId": 1, "unionId": "xxx" }
     */
    @PostMapping("/mini-login")
    public ResponseEntity<Map<String, Object>> miniLogin(@RequestBody Map<String, Object> body) {
        String code = (String) body.getOrDefault("code", "");
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String unionId = (String) body.getOrDefault("unionId", "");

        if (code.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "code 不能为空"));
        }

        Map<String, Object> result = miniProgramService.login(storeId, code, unionId);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(result);
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 小程序手机号授权绑定
     * POST /api/v1/wechat/mini-phone
     * { "code": "getPhoneNumber返回的code", "storeId": 1, "openid": "xxx" }
     */
    @PostMapping("/mini-phone")
    public ResponseEntity<Map<String, Object>> miniPhone(@RequestBody Map<String, Object> body) {
        String code = (String) body.getOrDefault("code", "");
        String openid = (String) body.getOrDefault("openid", "");
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;

        if (code.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "code 不能为空"));
        }

        Map<String, Object> result = miniProgramService.bindPhone(storeId, code, openid);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(result);
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 发送模板消息
     * POST /api/v1/wechat/send-template
     */
    @PostMapping("/send-template")
    public ResponseEntity<Map<String, Object>> sendTemplate(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String templateId = (String) body.get("templateId");
        @SuppressWarnings("unchecked")
        Map<String, String> data = (Map<String, String>) body.get("data");
        String url = (String) body.get("url");

        if (openid == null || templateId == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/templateId 不能为空"));
        }

        boolean ok = mpService.sendTemplateMessage(storeId, openid, templateId, data, url, null, null);
        return ResponseEntity.ok(Map.of("success", ok));
    }

    /**
     * 发送客服消息
     * POST /api/v1/wechat/send-text
     */
    @PostMapping("/send-text")
    public ResponseEntity<Map<String, Object>> sendText(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String content = (String) body.get("content");

        if (openid == null || content == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/content 不能为空"));
        }

        boolean ok = mpService.sendTextMessage(storeId, openid, content);
        return ResponseEntity.ok(Map.of("success", ok));
    }

    /**
     * 发送订单通知模板消息
     * POST /api/v1/wechat/order-notice
     */
    @PostMapping("/order-notice")
    public ResponseEntity<Map<String, Object>> orderNotice(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String orderNo = (String) body.get("orderNo");
        String productName = (String) body.get("productName");
        String amount = (String) body.get("amount");
        String status = (String) body.get("status");

        if (openid == null || orderNo == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/orderNo 不能为空"));
        }

        boolean ok = mpService.sendOrderNotice(storeId, openid, orderNo,
                productName != null ? productName : "",
                amount != null ? amount : "",
                status != null ? status : "",
                null);
        return ResponseEntity.ok(Map.of("success", ok));
    }

    /**
     * 发送小程序订阅消息
     * POST /api/v1/wechat/subscribe-send
     */
    @PostMapping("/subscribe-send")
    public ResponseEntity<Map<String, Object>> subscribeSend(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String templateId = (String) body.get("templateId");
        @SuppressWarnings("unchecked")
        Map<String, String> data = (Map<String, String>) body.get("data");
        String page = (String) body.get("page");

        if (openid == null || templateId == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/templateId 不能为空"));
        }

        boolean ok = miniProgramService.sendSubscribeMessage(storeId, openid, templateId, data, page);
        return ResponseEntity.ok(Map.of("success", ok));
    }
}
