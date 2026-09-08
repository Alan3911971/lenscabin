package com.lenscabin.api.controller;

import com.lenscabin.api.service.AlipayService;
import com.lenscabin.api.service.WechatPayService;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.audit.AuditLogger;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.BufferedReader;
import java.util.HashMap;
import java.util.Map;

/**
 * 支付API - 微信/支付宝扫码支付
 */
@RestController
@RequestMapping("/api/payment")
public class PaymentController {
    private static final Logger log = LoggerFactory.getLogger(PaymentController.class);

    private final WechatPayService wechatPayService;
    private final AlipayService alipayService;

    public PaymentController(WechatPayService wechatPayService, AlipayService alipayService) {
        this.wechatPayService = wechatPayService;
        this.alipayService = alipayService;
    }

    /**
     * POST /api/payment/wechat/create
     * 创建微信Native支付 → 返回QR码URL
     */
    @PostMapping("/wechat/create")
    public ResponseEntity<?> createWechatPayment(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        try {
            Long siteId = Long.valueOf(params.get("siteId").toString());
            Long orderId = Long.valueOf(params.get("orderId").toString());
            String domain = request.getServerName();

            PaymentRecord record = wechatPayService.createNativePayment(siteId, orderId, domain);
            AuditLogger.audit(AuditLogger.Module.SITE, "payment.wechat.create",
                    null, "{\"outTradeNo\":\"" + record.getOutTradeNo() + "\",\"amount\":" + record.getAmount() + "}", AuditLogger.Result.SUCCESS, null);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "outTradeNo", record.getOutTradeNo(),
                    "codeUrl", record.getCodeUrl(),
                    "amount", record.getAmount()
            ));
        } catch (Exception e) {
            log.error("创建微信支付失败", e);
            AuditLogger.audit(AuditLogger.Module.SITE, "payment.wechat.create",
                    null, null, AuditLogger.Result.FAIL, e.getClass().getSimpleName() + ":" + e.getMessage(),
                    "order", String.valueOf(params.get("orderId")), null, null);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    /**
     * POST /api/payment/wechat/notify
     * 微信支付回调通知（无需认证，微信直接POST）
     */
    @PostMapping("/wechat/notify")
    public ResponseEntity<String> wechatNotify(HttpServletRequest request) {
        try {
            String body = readBody(request);
            log.info("微信支付回调通知: {}", body);
            Long siteId = 1L; // TODO: 从notify URL参数或域名反查
            wechatPayService.handleNotify(request, body, siteId);
            AuditLogger.audit(AuditLogger.Module.SITE, "payment.wechat.notify",
                    null, "{\"status\":\"SUCCESS\"}", AuditLogger.Result.SUCCESS, null);
            return ResponseEntity.ok("{\"code\":\"SUCCESS\",\"message\":\"成功\"}");
        } catch (Exception e) {
            log.error("微信回调处理失败", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body("{\"code\":\"FAIL\",\"message\":\"" + e.getMessage() + "\"}");
        }
    }

    public ResponseEntity<?> queryWechatOrder(@RequestParam Long siteId, @RequestParam String outTradeNo) {
        try {
            String result = wechatPayService.queryOrder(siteId, outTradeNo);
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    // ====== 支付宝支付 ======

    @PostMapping("/alipay/create")
    public ResponseEntity<?> createAlipayPayment(@RequestBody Map<String, Object> params, HttpServletRequest request) {
        try {
            Long siteId = Long.valueOf(params.get("siteId").toString());
            Long orderId = Long.valueOf(params.get("orderId").toString());
            String domain = request.getServerName();

            PaymentRecord record = alipayService.createNativePayment(siteId, orderId, domain);
            AuditLogger.audit(AuditLogger.Module.SITE, "payment.alipay.create",
                    null, "{\"outTradeNo\":\"" + record.getOutTradeNo() + "\",\"amount\":" + record.getAmount() + "}", AuditLogger.Result.SUCCESS, null);
            return ResponseEntity.ok(Map.of(
                    "success", true,
                    "outTradeNo", record.getOutTradeNo(),
                    "codeUrl", record.getCodeUrl(),
                    "amount", record.getAmount()
            ));
        } catch (Exception e) {
            log.error("创建支付宝支付失败", e);
            AuditLogger.audit(AuditLogger.Module.SITE, "payment.alipay.create",
                    null, null, AuditLogger.Result.FAIL, e.getClass().getSimpleName() + ":" + e.getMessage(),
                    "order", String.valueOf(params.get("orderId")), null, null);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    @PostMapping("/alipay/notify")
    public ResponseEntity<String> alipayNotify(HttpServletRequest request) {
        try {
            Map<String, String> params = new HashMap<>();
            Map<String, String[]> paramMap = request.getParameterMap();
            for (Map.Entry<String, String[]> e : paramMap.entrySet()) {
                params.put(e.getKey(), e.getValue()[0]);
            }
            log.info("支付宝支付回调: {}", params);
            Long siteId = 1L; // TODO: 从notify URL参数或域名反查
            alipayService.handleNotify(params, siteId);
            AuditLogger.audit(AuditLogger.Module.SITE, "payment.alipay.notify",
                    null, null, AuditLogger.Result.SUCCESS, null, "payment", "alipay", null, null);
            return ResponseEntity.ok("success");
        } catch (Exception e) {
            log.error("支付宝回调处理失败", e);
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR).body("fail");
        }
    }

    @GetMapping("/alipay/query")
    public ResponseEntity<?> queryAlipayOrder(@RequestParam Long siteId, @RequestParam String outTradeNo) {
        try {
            String result = alipayService.queryOrder(siteId, outTradeNo);
            return ResponseEntity.ok(Map.of("success", true, "data", result));
        } catch (Exception e) {
            return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                    .body(Map.of("success", false, "message", e.getMessage()));
        }
    }

    private String readBody(HttpServletRequest request) {
        try {
            StringBuilder sb = new StringBuilder();
            BufferedReader reader = request.getReader();
            String line;
            while ((line = reader.readLine()) != null) sb.append(line);
            return sb.toString();
        } catch (Exception e) {
            return "";
        }
    }
}
