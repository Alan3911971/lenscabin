package com.lenscabin.api.controller;

import com.lenscabin.api.service.DouyinPayService;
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
    // 2026-11-30：知遇会员活动订单支付成功 → 自动入会
    private final com.lenscabin.saas.service.FissionService fissionService;
    // 2026-12-06：抖音担保交易回调验签
    private final DouyinPayService douyinPayService;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper = new com.fasterxml.jackson.databind.ObjectMapper();

    public PaymentNotifyController(OrderRepository orderRepo, PaymentRecordRepository paymentRecordRepo,
                                   SpectacleOrderRepository spectacleOrderRepo,
                                   com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger,
                                   com.lenscabin.saas.service.FissionService fissionService,
                                   DouyinPayService douyinPayService) {
        this.orderRepo = orderRepo;
        this.paymentRecordRepo = paymentRecordRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.sharePurchaseRewardTrigger = sharePurchaseRewardTrigger;
        this.fissionService = fissionService;
        this.douyinPayService = douyinPayService;
    }

    /**
     * 知遇会员活动订单支付成功 → 自动入会（幂等）。
     * 订单在 ApiOrderController.create 时已按「活动礼包商品」打上 subOrderType=FISSION_PLAN_{id}。
     */
    private void triggerFissionJoin(SpectacleOrder so, String orderNo) {
        try {
            if (so == null || so.getSubOrderType() == null) return;
            String tag = so.getSubOrderType();
            if (!tag.startsWith("FISSION_PLAN_")) return;
            Long planId = Long.valueOf(tag.substring("FISSION_PLAN_".length()));
            Map<String, Object> r = fissionService.autoJoinByOrder(
                    planId, so.getStoreId() == null ? 1L : so.getStoreId(), so.getMemberId(), orderNo);
            System.out.println("[WX Notify][Fission] 自动入会 order=" + orderNo + " -> " + r.get("status"));
        } catch (Exception e) {
            System.out.println("[Notify][Fission] 自动入会异常 order=" + orderNo + " err=" + e.getMessage());
        }
    }

    /**
     * 抖音担保交易回调
     * POST /api/v1/public/pay/douyin/notify
     *
     * <p>抖音要求 HTTP 200 + {"err_no":0,"err_tips":"success"}；返回非 0 会持续重试。
     * 入账口径与微信回调完全一致：lc_order / lc_spectacle_order 置 PAID → 分享奖励 → 知遇自动入会 → 记流水。</p>
     */
    @PostMapping(value = "/douyin/notify", produces = MediaType.APPLICATION_JSON_VALUE)
    public ResponseEntity<String> douyinNotify(@RequestBody String body) {
        System.out.println("[DY Notify] 收到抖音回调: " + body);
        try {
            com.fasterxml.jackson.databind.JsonNode node = objectMapper.readTree(body);
            // 抖音担保支付回调：{"timestamp","nonce","msg"(订单 json 字符串),"msg_signature","type"}
            // 验签 = SHA1( 排序后 [token, timestamp, nonce, msg] 拼接 )，业务字段全在 msg 里。
            String type = node.path("type").asText("");
            String timestamp = node.path("timestamp").asText("");
            String nonce = node.path("nonce").asText("");
            String signature = node.path("msg_signature").asText(node.path("signature").asText(""));
            String msgText = node.path("msg").asText("");

            if (!douyinPayService.verifyNotify(timestamp, nonce, msgText, signature)) {
                System.out.println("[DY Notify] 验签失败: " + body);
                return ResponseEntity.ok(douyinAck(40001, "sign check failed"));
            }
            if (!type.isEmpty() && !"payment".equals(type)) {
                System.out.println("[DY Notify] 非支付回调 type=" + type);
                return ResponseEntity.ok(douyinAck(0, "ignored"));
            }

            Map<String, String> params = new LinkedHashMap<>();
            com.fasterxml.jackson.databind.JsonNode msgNode = null;
            try { msgNode = objectMapper.readTree(msgText); } catch (Exception ignore) { }
            if (msgNode != null && msgNode.isObject()) {
                msgNode.fields().forEachRemaining(e -> {
                    var v = e.getValue();
                    if (v != null && !v.isNull()) {
                        params.put(e.getKey(), v.isValueNode() ? v.asText() : v.toString());
                    }
                });
            }

            String status = params.getOrDefault("status", "");
            String orderNo = params.getOrDefault("out_order_no", "");
            String transactionId = params.getOrDefault("channel_pay_id", "");
            String totalFee = params.getOrDefault("total_amount", "");

            if (orderNo.isBlank()) {
                System.out.println("[DY Notify] 缺少 out_order_no");
                return ResponseEntity.ok(douyinAck(40002, "missing out_order_no"));
            }
            if (!"SUCCESS".equalsIgnoreCase(status)) {
                // 非成功状态（关单/退款等）只确认收到，不改订单
                System.out.println("[DY Notify] 非成功状态 status=" + status + " order=" + orderNo);
                return ResponseEntity.ok(douyinAck(0, "success"));
            }

            Optional<Order> orderOpt = orderRepo.findByOrderNo(orderNo);
            if (orderOpt.isEmpty()) {
                System.out.println("[DY Notify] 订单不存在: " + orderNo);
                return ResponseEntity.ok(douyinAck(40003, "order not found"));
            }
            Order order = orderOpt.get();
            if (!"PAID".equals(order.getStatus())) {
                order.setStatus("PAID");
                order.setTransactionId(transactionId);
                order.setPayTime(LocalDateTime.now());
                order.setUpdatedAt(LocalDateTime.now());
                orderRepo.save(order);
                System.out.println("[DY Notify] 订单已更新为PAID: " + orderNo);
            }

            SpectacleOrder so = spectacleOrderRepo.findByOrderNo(orderNo).orElse(null);
            if (so != null) {
                if (!"PAID".equals(so.getStatus())) {
                    so.setStatus("PAID");
                    so.setPayTime(LocalDateTime.now());
                    so.setActualPayAmount(order.getTotalAmount());
                    so.setUpdatedAt(LocalDateTime.now());
                    spectacleOrderRepo.save(so);
                    System.out.println("[DY Notify] 后台订单已更新为PAID: " + orderNo);
                }
                // 好友首次购买 → 分享人得 ¥30 券
                sharePurchaseRewardTrigger.onOrderPaid(so.getId(), orderNo);
                // 知遇会员活动订单 → 自动入会
                triggerFissionJoin(so, orderNo);
            }

            savePaymentRecord(order, so, "DOUYIN", transactionId, totalFee, body);
            return ResponseEntity.ok(douyinAck(0, "success"));
        } catch (Exception e) {
            System.out.println("[DY Notify] 处理异常: " + e.getMessage());
            e.printStackTrace();
            return ResponseEntity.ok(douyinAck(50001, "internal error"));
        }
    }

    private String douyinAck(int errNo, String tips) {
        return "{\"err_no\":" + errNo + ",\"err_tips\":\"" + tips + "\"}";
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
                    // 2026-11-30：知遇会员活动订单 → 自动入会
                    triggerFissionJoin(so, orderNo);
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
                    // 2026-11-30：知遇会员活动订单 → 自动入会
                    triggerFissionJoin(so, orderNo);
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
