package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.merchant.service.MerchantWechatPayService;
import com.lenscabin.merchant.config.MerchantSessionUtils;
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
            // 状态用后台枚举里真实存在的 PENDING（待支付）。
            // 原值 "UNPAID" 不在 orders.html 的状态映射里，会渲染成没有徽章的裸文本。
            order.setStatus("PENDING");
            // orderSource 用 AGENT —— 后台 MerchantOrderController 的 switch 里有
            // "AGENT" -> "Agent语音对话开单" 的中文映射，orders.html 也有对应徽章。
            // 原值 "AI_GUIDE" 两处都没有，落到后台就是一行没人认得的英文。
            order.setOrderSource("AGENT");
            order.setChannelType("STORE");
            order.setOrderType("SPECTACLE");
            order.setNotes(notes);
            order.setOrderDate(LocalDateTime.now());
            // 记下单人，后台才知道这单是谁经手的。
            // 用 MerchantSessionUtils 而不是直接读 session：登录态的 key 是
            // merchantUserId / merchantUser，写成 userId / username 会永远读到 null。
            Long staffId = MerchantSessionUtils.currentUserId();
            if (staffId != null) {
                order.setStaffId(staffId);
                String uname = MerchantSessionUtils.currentUsername();
                if (uname != null) order.setStaffName(uname);
            }

            // 处方解析
            if (body.get("prescription") instanceof Map) {
                @SuppressWarnings("unchecked")
                Map<String, Object> rx = (Map<String, Object>) body.get("prescription");
                if (rx.get("leftSph") != null) order.setLeftSph(new BigDecimal(rx.get("leftSph").toString()));
                if (rx.get("leftCyl") != null) order.setLeftCyl(new BigDecimal(rx.get("leftCyl").toString()));
                if (rx.get("rightSph") != null) order.setRightSph(new BigDecimal(rx.get("rightSph").toString()));
                if (rx.get("rightCyl") != null) order.setRightCyl(new BigDecimal(rx.get("rightCyl").toString()));
                // 轴位：库里是 Integer，AI 可能给字符串或空
                if (rx.get("leftAxis") != null) {
                    Integer ax = toAxis(rx.get("leftAxis"));
                    if (ax != null) order.setLeftAxis(ax);
                }
                if (rx.get("rightAxis") != null) {
                    Integer ax = toAxis(rx.get("rightAxis"));
                    if (ax != null) order.setRightAxis(ax);
                }
                // 瞳距：左右眼是两个独立字段。原代码只写 rightPd，
                // 意味着"左眼 PD"永远查不到 —— 加工时只能靠猜，这里两边都写。
                if (rx.get("pd") != null) {
                    BigDecimal pd = safeDecimal(rx.get("pd"));
                    if (pd != null) {
                        order.setLeftPd(pd);
                        order.setRightPd(pd);
                    }
                }
                // 单眼瞳距（有的话优先于总瞳距）
                if (rx.get("leftPd") != null) {
                    BigDecimal v = safeDecimal(rx.get("leftPd"));
                    if (v != null) order.setLeftPd(v);
                }
                if (rx.get("rightPd") != null) {
                    BigDecimal v = safeDecimal(rx.get("rightPd"));
                    if (v != null) order.setRightPd(v);
                }
                // 散光轴位看不清时 AI 会给 null/空 —— 这里保持 null 不猜，
                // 加工台的「处方未录入」提示会拦住这类单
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

    /**
     * 轴位安全转 Integer（2026-10-17 新增）。
     * AI/OCR 可能给成字符串（"175"）、小数（175.0）或空串。
     * 直接 new Integer("") 会抛异常把整个开单打断 —— 转换失败宁可留 null 让加工台提示补录，
     * 也不能因为一个字段格式不对就开不出单。
     */
    private Integer toAxis(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            double d = Double.parseDouble(s);
            int i = (int) Math.round(d);
            // 轴位合法范围 0~180，超出说明是识别错了，不落库
            return (i >= 0 && i <= 180) ? i : null;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    /** 处方数值安全转 BigDecimal（同上：解析失败返回 null 而不是抛异常） */
    private BigDecimal safeDecimal(Object v) {
        if (v == null) return null;
        String s = String.valueOf(v).trim();
        if (s.isEmpty()) return null;
        try {
            return new BigDecimal(s);
        } catch (NumberFormatException e) {
            return null;
        }
    }

    private String genOrderNo() {
        return "AI" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", new Random().nextInt(10000));
    }
}
