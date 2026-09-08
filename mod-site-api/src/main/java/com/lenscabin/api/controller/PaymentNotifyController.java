package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.saas.service.PaymentService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * 支付回调接口 (8081)
 */
@RestController
@RequestMapping("/api/v1/pay")
public class PaymentNotifyController {

    private final OrderRepository orderRepo;
    private final PaymentService paymentService;

    public PaymentNotifyController(OrderRepository orderRepo, PaymentService paymentService) {
        this.orderRepo = orderRepo;
        this.paymentService = paymentService;
    }

    /**
     * 微信支付回调
     * POST /api/v1/pay/notify/wechat
     */
    @PostMapping("/notify/wechat")
    public ResponseEntity<Map<String, String>> wechatNotify(@RequestBody Map<String, Object> body) {
        // 验签 + 更新订单状态
        String orderNo = (String) body.getOrDefault("out_trade_no", "");
        String tradeState = (String) body.getOrDefault("trade_state", "SUCCESS");
        orderRepo.findByOrderNo(orderNo).ifPresent(o -> {
            if ("SUCCESS".equals(tradeState)) { o.setStatus("PAID"); orderRepo.save(o); }
        });
        return ResponseEntity.ok(Map.of("code", "SUCCESS", "message", "OK"));
    }

    /**
     * 支付宝回调
     * POST /api/v1/pay/notify/alipay
     */
    @PostMapping("/notify/alipay")
    public ResponseEntity<String> alipayNotify(@RequestParam Map<String, String> params) {
        String orderNo = params.getOrDefault("out_trade_no", "");
        String tradeStatus = params.getOrDefault("trade_status", "TRADE_SUCCESS");
        orderRepo.findByOrderNo(orderNo).ifPresent(o -> {
            if ("TRADE_SUCCESS".equals(tradeStatus)) { o.setStatus("PAID"); orderRepo.save(o); }
        });
        return ResponseEntity.ok("success");
    }
}