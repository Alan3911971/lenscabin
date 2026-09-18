package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.io.BufferedReader;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Map;
import java.util.Random;

/**
 * AI 开单支付：确认草稿 → 创建订单 → 生成微信付款码 → 回调确认收款
 */
@RestController
@RequestMapping("/merchant/api/pay")
public class MerchantAiPayController {
    private static final Logger log = LoggerFactory.getLogger(MerchantAiPayController.class);

    private final SpectacleOrderRepository orderRepo;
    private final PaymentRecordRepository payRecordRepo;
    private final MerchantWechatPayService wechatPayService;
    private final ObjectMapper mapper = new ObjectMapper();

    public MerchantAiPayController(SpectacleOrderRepository orderRepo,
                                   PaymentRecordRepository payRecordRepo,
                                   MerchantWechatPayService wechatPayService) {
        this.orderRepo = orderRepo;
        this.payRecordRepo = payRecordRepo;
        this.wechatPayService = wechatPayService;
    }

    /**
     * AI 草稿确认开单：创建订单并生成微信付款码
     * body: {storeId, customerName, customerPhone, prescription:{...}, frameName, lensName, actualAmount, notes}
     */
    @PostMapping("/native")
    public ResponseEntity<?> createAndPay(@RequestBody Map<String, Object> body, HttpSession session) {
        try {
            Long storeId = body.get("storeId") != null
                    ? Long.valueOf(body.get("storeId").toString())
                    : (Long) session.getAttribute("storeId");
            if (storeId == null) storeId = 1L;

            String customerName = str(body.get("customerName"));
            String customerPhone = str(body.get("customerPhone"));
            String frameName = str(body.get("frameName"));
            String lensName = str(body.get("lensName"));
            String notes = str(body.get("notes"));
            BigDecimal actualAmount = body.get("actualAmount") != null
                    ? new BigDecimal(body.get("actualAmount").toString())
                    : BigDecimal.ZERO;
            if (actualAmount.compareTo(BigDecimal.ZERO) <= 0) {
                return ResponseEntity.ok(Map.of("success", false, "message", "实收金额无效，请确认后再开单"));
            }

            // 创建后台配镜订单（未支付）
            SpectacleOrder order = new SpectacleOrder();
            order.setOrderNo(genOrderNo());
            order.setStoreId(storeId);
            order.setConsumerName(customerName);
            order.setConsumerPhone(customerPhone);
            order.setFrameName(frameName);
            order.setLensName(lensName);
            order.setTotalAmount(actualAmount);
            order.setActualPayAmount(actualAmount);
            order.setStatus("UNPAID");
            order.setOrderSource("AI_GUIDE");
            order.setOrderType("SPECTACLE");
            order.setNotes(notes);
            order.setOrderDate(LocalDateTime.now());

            // 处方解析
            if (body.get("prescription") instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> rx = (Map<String, Object>) body.get("prescription");
                if (rx.get("leftSph") != null) order.setLeftSph(new BigDecimal(rx.get("leftSph").toString()));
                if (rx.get("leftCyl") != null) order.setLeftCyl(new BigDecimal(rx.get("leftCyl").toString()));
                if (rx.get("rightSph") != null) order.setRightSph(new BigDecimal(rx.get("rightSph").toString()));
                if (rx.get("rightCyl") != null) order.setRightCyl(new BigDecimal(rx.get("rightCyl").toString()));
                if (rx.get("pd") != null) order.setRightPd(new BigDecimal(rx.get("pd").toString()));
            }
            orderRepo.save(order);

            // 生成微信付款码
            String notifyDomain = "sj.lenscabin.com";
            PaymentRecord record = wechatPayService.createNativePayment(storeId, order.getId(), notifyDomain);

            Map<String, Object> result = new HashMap<>();
            result.put("success", true);
            result.put("orderId", order.getId());
            result.put("orderNo", order.getOrderNo());
            result.put("amount", actualAmount);
            result.put("codeUrl", record.getCodeUrl());
            result.put("outTradeNo", record.getOutTradeNo());
            result.put("message", "付款码已生成，请顾客扫码支付");
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            log.error("AI开单生成付款码失败", e);
            return ResponseEntity.ok(Map.of("success", false, "message", "生成付款码失败：" + e.getMessage()));
        }
    }

    /**
     * 微信支付回调
     */
    @PostMapping("/wechat/notify")
    public String wechatNotify(HttpServletRequest request) {
        try {
            StringBuilder sb = new StringBuilder();
            try (BufferedReader reader = request.getReader()) {
                String line;
                while ((line = reader.readLine()) != null) sb.append(line);
            }
            // 从 PaymentRecord 匹配 siteId：先解析 out_trade_no 查记录
            String raw = sb.toString();
            Long siteId = resolveSiteId(raw);
            wechatPayService.handleNotify(request, raw, siteId);
            return "{\"code\":\"SUCCESS\",\"message\":\"成功\"}";
        } catch (Exception e) {
            log.error("微信回调处理失败", e);
            return "{\"code\":\"FAIL\",\"message\":\"" + e.getMessage() + "\"}";
        }
    }

    private Long resolveSiteId(String raw) {
        try {
            JsonNode node = mapper.readTree(raw);
            String outTradeNo = node.path("resource").path("out_trade_no").asText();
            if (!outTradeNo.isEmpty()) {
                PaymentRecord rec = payRecordRepo.findByOutTradeNo(outTradeNo).orElse(null);
                if (rec != null) return rec.getSiteId();
            }
        } catch (Exception ignored) {
        }
        return 1L;
    }

    /**
     * 查询支付状态
     */
    @GetMapping("/status")
    public ResponseEntity<?> status(@RequestParam Long orderId) {
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            return ResponseEntity.ok(Map.of("success", false, "message", "订单不存在"));
        }
        Map<String, Object> result = new HashMap<>();
        result.put("success", true);
        result.put("orderId", order.getId());
        result.put("orderNo", order.getOrderNo());
        result.put("status", order.getStatus());
        result.put("paid", "PAID".equals(order.getStatus()));
        result.put("amount", order.getTotalAmount());
        result.put("payTime", order.getPayTime() != null ? order.getPayTime().toString() : null);
        return ResponseEntity.ok(result);
    }

    private String str(Object v) {
        return v == null ? "" : v.toString();
    }

    private String genOrderNo() {
        return "AI" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", new Random().nextInt(10000));
    }
}
