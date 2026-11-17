package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 支付回调接口 (8081)
 * 微信V2: POST /api/v1/public/pay/wechat/notify (XML)
 * 支付宝: POST /api/v1/public/pay/alipay/notify (form)
 */
@RestController
@RequestMapping("/api/v1/public/pay")
public class PaymentNotifyController {

    private static final String WX_APPID = "wx05a588674344ed25";
    private static final String WX_MCH_ID = "1440071102";
    private static final String WX_API_KEY = "NanJingweitingwangluokejigaabbxy";

    private final OrderRepository orderRepo;
    private final PaymentRecordRepository paymentRecordRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：好友首次购买 → 分享人得 ¥30 券
    private final com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger;

    public PaymentNotifyController(OrderRepository orderRepo, PaymentRecordRepository paymentRecordRepo,
                                   SpectacleOrderRepository spectacleOrderRepo,
                                   com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger) {
        this.orderRepo = orderRepo;
        this.paymentRecordRepo = paymentRecordRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.sharePurchaseRewardTrigger = sharePurchaseRewardTrigger;
    }

    /**
     * 微信支付V2回调 - XML格式
     * POST /api/v1/public/pay/wechat/notify
     */
    @PostMapping(value = "/wechat/notify", consumes = MediaType.APPLICATION_XML_VALUE, produces = MediaType.APPLICATION_XML_VALUE)
    public ResponseEntity<String> wechatNotify(@RequestBody String xmlBody) {
        System.out.println("[WX Notify] 收到微信回调: " + xmlBody);
        try {
            Map<String, String> params = parseXml(xmlBody);
            String returnCode = params.get("return_code");
            String resultCode = params.get("result_code");
            String orderNo = params.get("out_trade_no");
            String transactionId = params.get("transaction_id");
            String totalFee = params.get("total_fee");
            String timeEnd = params.get("time_end");

            // 验签
            if (!verifyWechatSign(params)) {
                System.out.println("[WX Notify] 验签失败: " + orderNo);
                return ResponseEntity.ok(buildXmlResponse("FAIL", "签名验证失败"));
            }

            if (!"SUCCESS".equals(returnCode) || !"SUCCESS".equals(resultCode)) {
                System.out.println("[WX Notify] 支付失败: return_code=" + returnCode + ", result_code=" + resultCode);
                return ResponseEntity.ok(buildXmlResponse("SUCCESS", "OK"));
            }

            // 更新订单
            Optional<Order> orderOpt = orderRepo.findByOrderNo(orderNo);
            if (orderOpt.isPresent()) {
                Order order = orderOpt.get();
                if (!"PAID".equals(order.getStatus())) {
                    order.setStatus("PAID");
                    order.setTransactionId(transactionId);
                    if (timeEnd != null && !timeEnd.isEmpty()) {
                        try {
                            order.setPayTime(LocalDateTime.parse(timeEnd, DateTimeFormatter.ofPattern("yyyyMMddHHmmss")));
                        } catch (Exception e) {
                            order.setPayTime(LocalDateTime.now());
                        }
                    } else {
                        order.setPayTime(LocalDateTime.now());
                    }
                    order.setUpdatedAt(LocalDateTime.now());
                    orderRepo.save(order);
                    System.out.println("[WX Notify] 订单已更新为PAID: " + orderNo);
                }

                // 同步更新商家后台订单(lc_spectacle_order)
                SpectacleOrder so = spectacleOrderRepo.findByOrderNo(orderNo).orElse(null);
                if (so != null) {
                    if (!"PAID".equals(so.getStatus())) {
                        so.setStatus("PAID");
                        so.setPayTime(LocalDateTime.now());
                        so.setActualPayAmount(order.getTotalAmount());
                        so.setUpdatedAt(LocalDateTime.now());
                        spectacleOrderRepo.save(so);
                        System.out.println("[WX Notify] 后台订单已更新为PAID: " + orderNo);
                    }
                    // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：好友首次购买 → 分享人得 ¥30 券
                    sharePurchaseRewardTrigger.onOrderPaid(so.getId(), orderNo);
                } else {
                    System.out.println("[WX Notify] 后台订单不存在，创建同步: " + orderNo);
                }

                // 记录支付流水
                savePaymentRecord(order, so, "WECHAT", transactionId, totalFee, xmlBody);
            } else {
                System.out.println("[WX Notify] 订单不存在: " + orderNo);
            }

            return ResponseEntity.ok(buildXmlResponse("SUCCESS", "OK"));
        } catch (Exception e) {
            System.out.println("[WX Notify] 处理异常: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.ok(buildXmlResponse("FAIL", e.getMessage()));
        }
    }

    /**
     * 支付宝回调 - 表单格式
     * POST /api/v1/public/pay/alipay/notify
     */
    @PostMapping("/alipay/notify")
    public ResponseEntity<String> alipayNotify(@RequestParam Map<String, String> params) {
        System.out.println("[Alipay Notify] 收到支付宝回调: " + params);
        try {
            String tradeStatus = params.get("trade_status");
            String orderNo = params.get("out_trade_no");
            String tradeNo = params.get("trade_no");
            String totalAmount = params.get("total_amount");
            String gmtPayment = params.get("gmt_payment");

            if (!"TRADE_SUCCESS".equals(tradeStatus) && !"TRADE_FINISHED".equals(tradeStatus)) {
                System.out.println("[Alipay Notify] 非成功状态: " + tradeStatus);
                return ResponseEntity.ok("success");
            }

            // 更新订单
            Optional<Order> orderOpt = orderRepo.findByOrderNo(orderNo);
            if (orderOpt.isPresent()) {
                Order order = orderOpt.get();
                if (!"PAID".equals(order.getStatus())) {
                    order.setStatus("PAID");
                    order.setTransactionId(tradeNo);
                    if (gmtPayment != null && !gmtPayment.isEmpty()) {
                        try {
                            order.setPayTime(LocalDateTime.parse(gmtPayment, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
                        } catch (Exception e) {
                            order.setPayTime(LocalDateTime.now());
                        }
                    } else {
                        order.setPayTime(LocalDateTime.now());
                    }
                    order.setUpdatedAt(LocalDateTime.now());
                    orderRepo.save(order);
                    System.out.println("[Alipay Notify] 订单已更新为PAID: " + orderNo);
                }

                // 同步更新商家后台订单(lc_spectacle_order)
                SpectacleOrder so = spectacleOrderRepo.findByOrderNo(orderNo).orElse(null);
                if (so != null) {
                    if (!"PAID".equals(so.getStatus())) {
                        so.setStatus("PAID");
                        so.setPayTime(LocalDateTime.now());
                        so.setActualPayAmount(order.getTotalAmount());
                        so.setUpdatedAt(LocalDateTime.now());
                        spectacleOrderRepo.save(so);
                        System.out.println("[Alipay Notify] 后台订单已更新为PAID: " + orderNo);
                    }
                }

                // 记录支付流水
                String amount = totalAmount != null ? String.valueOf((int)(Double.parseDouble(totalAmount) * 100)) : "0";
                savePaymentRecord(order, so, "ALIPAY", tradeNo, amount, params.toString());
            }

            return ResponseEntity.ok("success");
        } catch (Exception e) {
            System.out.println("[Alipay Notify] 处理异常: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.ok("fail");
        }
    }

    private void savePaymentRecord(Order order, SpectacleOrder so, String platform, String transactionId, String totalFee, String raw) {
        try {
            // 检查是否已存在
            if (paymentRecordRepo.findByOutTradeNo(order.getOrderNo()).isPresent()) {
                System.out.println("[PaymentRecord] 流水已存在: " + order.getOrderNo());
                return;
            }
            PaymentRecord pr = new PaymentRecord();
            pr.setSiteId(order.getSiteId() != null ? order.getSiteId() : 1L);
            // 支付流水关联后台订单ID（商家后台用这个查询）
            pr.setOrderId(so != null ? so.getId() : order.getId());
            pr.setOutTradeNo(order.getOrderNo());
            pr.setPlatform(platform);
            pr.setAmount(totalFee != null ? new BigDecimal(totalFee).divide(BigDecimal.valueOf(100), 2, BigDecimal.ROUND_HALF_UP) : order.getTotalAmount());
            pr.setStatus("PAID");
            pr.setTransactionId(transactionId);
            pr.setPaidAt(LocalDateTime.now());
            pr.setNotifyRaw(raw);
            pr.setCreatedAt(LocalDateTime.now());
            pr.setUpdatedAt(LocalDateTime.now());
            paymentRecordRepo.save(pr);
            System.out.println("[PaymentRecord] 流水已保存: " + order.getOrderNo() + ", orderId=" + pr.getOrderId());
        } catch (Exception e) {
            System.out.println("[PaymentRecord] 保存失败: " + e.getMessage());
        }
    }

    private boolean verifyWechatSign(Map<String, String> params) {
        try {
            String sign = params.get("sign");
            if (sign == null || sign.isEmpty()) return false;
            SortedMap<String, String> sorted = new TreeMap<>();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (!"sign".equals(entry.getKey()) && entry.getValue() != null && !entry.getValue().isEmpty()) {
                    sorted.put(entry.getKey(), entry.getValue());
                }
            }
            StringBuilder sb = new StringBuilder();
            for (Map.Entry<String, String> entry : sorted.entrySet()) {
                sb.append(entry.getKey()).append("=").append(entry.getValue()).append("&");
            }
            sb.append("key=").append(WX_API_KEY);
            String calculated = md5(sb.toString()).toUpperCase();
            return calculated.equals(sign.toUpperCase());
        } catch (Exception e) {
            System.out.println("[WX Notify] 验签异常: " + e.getMessage());
            return false;
        }
    }

    private String md5(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("MD5");
        byte[] digest = md.digest(input.getBytes("UTF-8"));
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) {
            sb.append(String.format("%02x", b));
        }
        return sb.toString();
    }

    private Map<String, String> parseXml(String xml) {
        Map<String, String> result = new HashMap<>();
        try {
            javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            javax.xml.parsers.DocumentBuilder builder = factory.newDocumentBuilder();
            org.w3c.dom.Document doc = builder.parse(new java.io.ByteArrayInputStream(xml.getBytes("UTF-8")));
            org.w3c.dom.NodeList nodes = doc.getDocumentElement().getChildNodes();
            for (int i = 0; i < nodes.getLength(); i++) {
                org.w3c.dom.Node node = nodes.item(i);
                if (node.getNodeType() == org.w3c.dom.Node.ELEMENT_NODE) {
                    result.put(node.getNodeName(), node.getTextContent());
                }
            }
        } catch (Exception e) {
            System.out.println("[WX Notify] XML解析失败: " + e.getMessage());
        }
        return result;
    }

    private String buildXmlResponse(String returnCode, String returnMsg) {
        return "<xml><return_code><![CDATA[" + returnCode + "]]></return_code><return_msg><![CDATA[" + returnMsg + "]]></return_msg></xml>";
    }
}
