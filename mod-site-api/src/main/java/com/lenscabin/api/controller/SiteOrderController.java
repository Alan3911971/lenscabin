package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.OrderItem;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.repository.OrderItemRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.client.RestTemplate;
import org.springframework.http.*;
import jakarta.servlet.http.HttpServletResponse;

import java.math.BigDecimal;
import java.security.MessageDigest;
import java.security.SecureRandom;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.*;
import java.time.LocalDateTime;

@RestController
@RequestMapping("/api/v1/public")
public class SiteOrderController {

    private static long orderSeq = 1000;
    private final RestTemplate restTemplate = new RestTemplate();
    private final OrderRepository orderRepo;
    private final OrderItemRepository itemRepo;
    private final UserRepository userRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final FirstOrderDiscountRepository firstOrderRepo;

    public SiteOrderController(OrderRepository orderRepo, OrderItemRepository itemRepo, UserRepository userRepo, SpectacleOrderRepository spectacleOrderRepo,
                               FirstOrderDiscountRepository firstOrderRepo) {
        this.orderRepo = orderRepo;
        this.itemRepo = itemRepo;
        this.userRepo = userRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.firstOrderRepo = firstOrderRepo;
    }
    /** 已支付订单号缓存：orderNo -> 首次确认时间戳。
     *  <p>仅作「快速命中」用：未命中会回查微信/支付宝（queryWechatOrder/queryAlipayOrder），
     *  因此淘汰或过期都不影响正确性，只多一次第三方查询。
     *  <p>必须有界 + 有过期：原实现只 put 不删、无过期，随订单量无限增长直至 OOM。 */
    private static final java.util.concurrent.ConcurrentHashMap<String, Long> PAID_ORDERS = new java.util.concurrent.ConcurrentHashMap<>();
    private static final int PAID_CACHE_MAX = 2000;
    private static final long PAID_CACHE_TTL_MS = 30 * 60 * 1000L;
    private static final String WX_ORDER_QUERY_URL = "https://api.mch.weixin.qq.com/pay/orderquery";

    private static final String WX_APPID = "wx05a588674344ed25";
    private static final String WX_APP_SECRET = "2be90047bfbc6c393464191c8f52117a";
    private static final String WX_MCH_ID = "1440071102";
    private static final String WX_API_KEY = "NanJingweitingwangluokejigaabbxy";
    private static final String WX_UNIFIED_ORDER_URL = "https://api.mch.weixin.qq.com/pay/unifiedorder";
    private static final String WX_JSAPI_TICKET_URL = "https://api.weixin.qq.com/cgi-bin/ticket/getticket";
    private static final String WX_TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/token";
    private static final String WX_OAUTH_AUTH_URL = "https://open.weixin.qq.com/connect/oauth2/authorize";
    private static final String WX_OAUTH_TOKEN_URL = "https://api.weixin.qq.com/sns/oauth2/access_token";

    private static final String ALIPAY_APP_ID = "2021006180608782";
    private static final String ALIPAY_GATEWAY = "https://openapi.alipay.com/gateway.do";

    /** openid 缓存：orderNo -> openid（OAuth 回调写入，JSAPI 下单读取） */
    private static final java.util.concurrent.ConcurrentHashMap<String, String> OPENID_CACHE = new java.util.concurrent.ConcurrentHashMap<>();
    /** 微信 access_token 缓存 */
    private static volatile String wxAccessToken = "";
    private static volatile long wxAccessTokenExpire = 0L;
    /** 微信 jsapi_ticket 缓存 */
    private static volatile String wxJsapiTicket = "";
    private static volatile long wxJsapiTicketExpire = 0L;
    private static final com.fasterxml.jackson.databind.ObjectMapper MAPPER = new com.fasterxml.jackson.databind.ObjectMapper();

    @PostMapping("/orders")
    public Map<String, Object> createOrder(@RequestBody Map<String, Object> data) {
        orderSeq++;
        String orderNo = "LC" + System.currentTimeMillis() + orderSeq;
        Long orderId = orderSeq;
        // 首单优惠：方法级声明，供下单响应回传折后金额（PC站支付金额由前端传，必须回传才不会按原价收款）
        BigDecimal originalTotal = BigDecimal.ZERO;
        BigDecimal firstOrderDiscountAmount = BigDecimal.ZERO;
        boolean isFirstOrder = false;
        BigDecimal payableTotal = null;
        try {
            String phone = data.get("phone") != null ? data.get("phone").toString() : "";
            String addr = data.get("addr") != null ? data.get("addr").toString() : "";
            BigDecimal total = new BigDecimal(data.get("total") != null ? data.get("total").toString() : "0");
            Long userId = 0L;
            if (!phone.isEmpty()) {
                var userOpt = userRepo.findBySiteIdAndUsername(1L, phone);
                if (userOpt.isPresent()) userId = userOpt.get().getId();
            }

            // ---- 新用户首单优惠（营销中心「首单优惠」配置：启用 + 未过期 + 该客户无已支付订单）----
            // 注意：PC站下单金额原本完全取前端传值，这里在后端算折扣并以折后价落库；
            // 折后价通过响应体 payTotal 回传，前端必须用 payTotal 发起支付，
            // 否则会出现「订单是折后价、微信却按原价收款」的资损问题。
            originalTotal = total;
            try {
                FirstOrderDiscount foCfg = firstOrderRepo.findFirstByStoreId(1L).orElse(null);
                boolean foActive = foCfg != null && foCfg.getEnabled() != null && foCfg.getEnabled() == 1
                        && (foCfg.getEndTime() == null || LocalDateTime.now().isBefore(foCfg.getEndTime()));
                if (foActive && total.compareTo(BigDecimal.ZERO) > 0) {
                    List<String> paidStatuses = List.of("PAID", "SHIPPED", "DELIVERED", "COMPLETED");
                    long paidCount;
                    if (userId != null && userId > 0) {
                        paidCount = orderRepo.countByUserIdAndStatusIn(userId, paidStatuses);
                    } else if (!phone.isEmpty()) {
                        // PC站游客下单：按手机号判定首单
                        paidCount = orderRepo.countByPhoneAndStatusIn(phone, paidStatuses);
                    } else {
                        paidCount = 1; // 既无用户也无手机号，无法判定首单，不打折
                    }
                    if (paidCount == 0) {
                        isFirstOrder = true;
                        BigDecimal rate = foCfg.getDiscountRate() != null ? foCfg.getDiscountRate() : new BigDecimal("0.80");
                        BigDecimal payAmount = total.multiply(rate).setScale(2, java.math.RoundingMode.HALF_UP);
                        firstOrderDiscountAmount = total.subtract(payAmount);
                        total = payAmount;
                        System.out.println("[SiteOrder] 首单优惠生效 userId=" + userId + " phone=" + phone
                                + " 原价=" + originalTotal + " 立减=" + firstOrderDiscountAmount + " 应付=" + total);
                    }
                }
            } catch (Exception foe) {
                // 折扣计算失败绝不阻断下单，回退原价
                System.out.println("[SiteOrder] 首单优惠计算失败，按原价下单: " + foe.getMessage());
                total = originalTotal;
                firstOrderDiscountAmount = BigDecimal.ZERO;
                isFirstOrder = false;
            }
            payableTotal = total;

            Order order = new Order();
            order.setOrderNo(orderNo);
            order.setSiteId(1L);
            order.setUserId(userId);
            order.setPhone(phone);
            order.setTotalAmount(total);
            order.setDiscountAmount(firstOrderDiscountAmount);
            order.setIsFirstOrder(isFirstOrder ? 1 : 0);
            order.setStatus("PENDING");
            order.setShippingAddress(addr);
            String recipient = data.get("recipient") != null ? data.get("recipient").toString() : "";
            order.setReceiverName(recipient);
            String ft = data.get("fulfillmentType") != null ? data.get("fulfillmentType").toString() : "delivery";
            String payMethod = data.get("paymentMethod") != null ? data.get("paymentMethod").toString() : "WECHAT";
            order.setFulfillmentType(ft);
            order.setPaymentMethod(payMethod);
            if ("self_pickup".equals(ft) && data.get("pickupStore") != null) {
                order.setPickupStore(data.get("pickupStore").toString());
            }
                    order.setProcessingStatus("PENDING");
            Object rxObj = data.get("prescription");
            if (rxObj instanceof Map) {
                Map<?, ?> rx = (Map<?, ?>) rxObj;
                if (rx.get("rSph") != null) order.setRSph(rx.get("rSph").toString());
                if (rx.get("rCyl") != null) order.setRCyl(rx.get("rCyl").toString());
                if (rx.get("rAxis") != null) order.setRAxis(rx.get("rAxis").toString());
                if (rx.get("lSph") != null) order.setLSph(rx.get("lSph").toString());
                if (rx.get("lCyl") != null) order.setLCyl(rx.get("lCyl").toString());
                if (rx.get("lAxis") != null) order.setLAxis(rx.get("lAxis").toString());
                if (rx.get("pd") != null) order.setPd(rx.get("pd").toString());
            }
            order.setCreatedAt(LocalDateTime.now());
            order.setUpdatedAt(LocalDateTime.now());
            Order saved = orderRepo.save(order);
            // 落明细
            Object itemsObj = data.get("items");
            if (saved.getId() != null && itemsObj instanceof List) {
                for (Object o : (List<?>) itemsObj) {
                    if (!(o instanceof Map)) continue;
                    Map<?, ?> it = (Map<?, ?>) o;
                    try {
                        OrderItem oi = new OrderItem();
                        oi.setOrderId(saved.getId());
                        oi.setItemType("FRAME");
                        if (it.get("id") != null) oi.setFrameId(Long.valueOf(it.get("id").toString()));
                        oi.setFrameName(it.get("name") != null ? it.get("name").toString() : "眼镜");
                        oi.setFrameImage(it.get("image") != null ? it.get("image").toString() : null);
                        if (it.get("material") != null) oi.setMaterial(it.get("material").toString());
                        oi.setQuantity(it.get("qty") != null ? Integer.parseInt(it.get("qty").toString()) : 1);
                        BigDecimal p = new BigDecimal(it.get("price") != null ? it.get("price").toString() : "0");
                        oi.setPrice(p);
                        oi.setSubtotal(p.multiply(BigDecimal.valueOf(oi.getQuantity())));
                        itemRepo.save(oi);
                    } catch (Exception ie) {
                        System.out.println("[SiteOrder] 明细落库失败: " + ie.getMessage());
                    }
                }
            }
            // 同步创建商家后台订单(lc_spectacle_order)，使前台订单在后台可见并可走加工流程
            try {
                SpectacleOrder so = new SpectacleOrder();
                so.setOrderNo(orderNo);
                so.setStoreId(1L);
                so.setMemberId(userId > 0 ? userId : null);
                so.setConsumerName(data.get("recipient") != null ? data.get("recipient").toString() : "线上用户");
                so.setConsumerPhone(phone);
                so.setTotalAmount(total);
                so.setActualPayAmount(total);
                so.setFirstOrderDiscount(firstOrderDiscountAmount);
                so.setStatus("PENDING");
                so.setProcessingStatus("PENDING");
                so.setOrderSource("ONLINE");
                so.setOrderType("NORMAL");
                so.setMarketingType("NONE");
                so.setChannelType("ONLINE");
                so.setDeliveryMode("self_pickup".equals(ft) ? "PICKUP" : "EXPRESS");
                so.setReceiverName(data.get("recipient") != null ? data.get("recipient").toString() : "");
                so.setReceiverPhone(phone);
                so.setReceiverAddress(addr);
                so.setPaymentMethod(payMethod != null ? payMethod.toUpperCase() : "WECHAT");
                so.setPayTime(null); // 支付回调时更新
                so.setNotes("前台线上下单，关联订单号: " + orderNo);
                so.setCreatedAt(LocalDateTime.now());
                so.setUpdatedAt(LocalDateTime.now());
                // 取第一个商品作为镜架信息
                if (saved.getId() != null && itemsObj instanceof List) {
                    List<?> items = (List<?>) itemsObj;
                    if (!items.isEmpty() && items.get(0) instanceof Map) {
                        Map<?, ?> first = (Map<?, ?>) items.get(0);
                        if (first.get("id") != null) so.setFrameId(Long.valueOf(first.get("id").toString()));
                        so.setFrameName(first.get("name") != null ? first.get("name").toString() : "眼镜");
                        if (first.get("price") != null) so.setFramePrice(new BigDecimal(first.get("price").toString()));
                    }
                }
                // 验光信息
                if (rxObj instanceof Map) {
                    Map<?, ?> rx = (Map<?, ?>) rxObj;
                    if (rx.get("rSph") != null) so.setRightSph(new BigDecimal(rx.get("rSph").toString()));
                    if (rx.get("rCyl") != null) so.setRightCyl(new BigDecimal(rx.get("rCyl").toString()));
                    if (rx.get("rAxis") != null) so.setRightAxis(Integer.valueOf(rx.get("rAxis").toString()));
                    if (rx.get("lSph") != null) so.setLeftSph(new BigDecimal(rx.get("lSph").toString()));
                    if (rx.get("lCyl") != null) so.setLeftCyl(new BigDecimal(rx.get("lCyl").toString()));
                    if (rx.get("lAxis") != null) so.setLeftAxis(Integer.valueOf(rx.get("lAxis").toString()));
                    if (rx.get("pd") != null) so.setLeftPd(new BigDecimal(rx.get("pd").toString()));
                }
                spectacleOrderRepo.save(so);
                System.out.println("[SiteOrder] 同步创建后台订单成功: " + orderNo);
            } catch (Exception soe) {
                System.out.println("[SiteOrder] 同步创建后台订单失败: " + soe.getMessage());
                soe.printStackTrace();
            }
        } catch (Exception e) {
            // 落库失败不阻断下单流程
            System.out.println("[SiteOrder] 订单落库失败: " + e.getMessage());
        }
        Map<String, Object> result = new HashMap<>();
        result.put("id", orderId);
        result.put("order_no", orderNo);
        result.put("status", "PENDING");
        // ★ 回传折后金额：PC站支付金额由前端传入，前端必须用这个 total 发起支付
        result.put("total", payableTotal != null ? payableTotal : data.get("total"));
        result.put("pay_total", payableTotal != null ? payableTotal : data.get("total"));
        result.put("original_total", originalTotal);
        result.put("discount", firstOrderDiscountAmount);
        result.put("is_first_order", isFirstOrder ? 1 : 0);
        result.put("items", data.get("items"));
        result.put("recipient", data.get("recipient"));
        result.put("phone", data.get("phone"));
        result.put("addr", data.get("addr"));
        Map<String, Object> resp = new HashMap<>();
        resp.put("code", 0);
        resp.put("data", result);
        resp.put("msg", "success");
        return resp;
    }

    @PostMapping("/pay/mock")
    public Map<String, Object> mockPay(@RequestParam("order_id") Long orderId) {
        Map<String, Object> result = new HashMap<>();
        result.put("trade_no", "MOCK" + System.currentTimeMillis());
        result.put("mock", true);
        result.put("order_id", orderId);
        Map<String, Object> resp = new HashMap<>();
        resp.put("code", 0);
        resp.put("data", result);
        resp.put("msg", "success");
        return resp;
    }

    @PostMapping("/pay/wechat")
    public Map<String, Object> wechatPay(@RequestBody Map<String, Object> data) {
        try {
            String orderNo = data.get("order_no") != null ? data.get("order_no").toString() : "LC" + System.currentTimeMillis();
            int totalFee = data.get("total") != null ? Integer.parseInt(data.get("total").toString()) : 1;
            String nonceStr = generateNonceStr();
            SortedMap<String, String> params = new TreeMap<>();
            params.put("appid", WX_APPID);
            params.put("mch_id", WX_MCH_ID);
            params.put("nonce_str", nonceStr);
            params.put("body", "LensCabin-Order-" + orderNo);
            params.put("out_trade_no", orderNo);
            params.put("total_fee", String.valueOf(totalFee));
            params.put("spbill_create_ip", "127.0.0.1");
            params.put("notify_url", "https://lenscabin.com/api/v1/public/pay/wechat/notify");
            params.put("trade_type", "NATIVE");
            params.put("product_id", orderNo);
            String sign = generateSign(params, WX_API_KEY);
            params.put("sign", sign);
            String xml = toXml(params);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_XML);
            HttpEntity<byte[]> request = new HttpEntity<>(xml.getBytes("UTF-8"), headers);
            byte[] respBytes = restTemplate.postForObject(WX_UNIFIED_ORDER_URL, request, byte[].class);
            String response = respBytes != null ? new String(respBytes, "UTF-8") : null;
            if (response == null) return errorResp("微信支付接口无响应");
            Map<String, String> resp = parseXml(response);
            if (!"SUCCESS".equals(resp.get("return_code"))) return errorResp("微信返回错误: " + resp.get("return_msg"));
            if (!"SUCCESS".equals(resp.get("result_code"))) return errorResp("下单失败: " + resp.get("err_code_des"));
            String codeUrl = resp.get("code_url");
            if (codeUrl == null || codeUrl.isEmpty()) return errorResp("未获取到二维码链接");
            Map<String, Object> result = new HashMap<>();
            result.put("code_url", codeUrl);
            result.put("order_no", orderNo);
            result.put("total_fee", totalFee);
            Map<String, Object> responseMap = new HashMap<>();
            responseMap.put("code", 0);
            responseMap.put("data", result);
            responseMap.put("msg", "success");
            return responseMap;
        } catch (Exception e) {
            return errorResp("微信支付异常: " + e.getMessage());
        }
    }

    // ==================== 微信 JSAPI 支付（微信内置浏览器拉起）====================

    /** 1) 跳转微信 OAuth 授权页（snsapi_base 静默拿 code），state 携带订单号 */
    @GetMapping("/wechat/oauth")
    public void wechatOAuth(@RequestParam(value = "order_no", required = false) String orderNo,
                            HttpServletResponse response) throws Exception {
        String redirectUri = java.net.URLEncoder.encode(
                "https://lenscabin.com/api/v1/public/wechat/oauth/callback", "UTF-8");
        String state = orderNo != null ? orderNo : "";
        String url = WX_OAUTH_AUTH_URL + "?appid=" + WX_APPID
                + "&redirect_uri=" + redirectUri
                + "&response_type=code&scope=snsapi_base"
                + "&state=" + java.net.URLEncoder.encode(state, "UTF-8")
                + "#wechat_redirect";
        response.sendRedirect(url);
    }

    /** 2) OAuth 回调：code 换 openid，缓存后跳回收银台 */
    @GetMapping("/wechat/oauth/callback")
    public void wechatOAuthCallback(@RequestParam("code") String code,
                                    @RequestParam(value = "state", required = false) String state,
                                    HttpServletResponse response) throws Exception {
        try {
            String url = WX_OAUTH_TOKEN_URL + "?appid=" + WX_APPID
                    + "&secret=" + WX_APP_SECRET
                    + "&code=" + code + "&grant_type=authorization_code";
            String body = restTemplate.getForObject(url, String.class);
            String openid = "";
            if (body != null) {
                var node = MAPPER.readTree(body);
                openid = node.path("openid").asText("");
            }
            String orderNo = state != null ? state : "";
            if (!orderNo.isEmpty() && !openid.isEmpty()) {
                OPENID_CACHE.put(orderNo, openid);
            }
            String back = "https://lenscabin.com/checkout.html?jsapi=1&order_no=" + java.net.URLEncoder.encode(orderNo, "UTF-8");
            response.sendRedirect(back);
        } catch (Exception e) {
            response.sendRedirect("https://lenscabin.com/checkout.html?jsapi_err=" + java.net.URLEncoder.encode(e.getMessage(), "UTF-8"));
        }
    }

    /** 3) JSAPI 统一下单：trade_type=JSAPI + openid → prepay_id + 前端调起签名 */
    @PostMapping("/pay/wechat/jsapi")
    public Map<String, Object> wechatJsapiPay(@RequestBody Map<String, Object> data) {
        try {
            String orderNo = data.get("order_no") != null ? data.get("order_no").toString() : "";
            int totalFee = data.get("total") != null ? Integer.parseInt(data.get("total").toString()) : 1;
            String openid = OPENID_CACHE.getOrDefault(orderNo, "");
            if (openid.isEmpty()) return errorResp("缺少openid，请先微信授权");
            String nonceStr = generateNonceStr();
            SortedMap<String, String> params = new TreeMap<>();
            params.put("appid", WX_APPID);
            params.put("mch_id", WX_MCH_ID);
            params.put("nonce_str", nonceStr);
            params.put("body", "LensCabin-Order-" + orderNo);
            params.put("out_trade_no", orderNo);
            params.put("total_fee", String.valueOf(totalFee));
            params.put("spbill_create_ip", "127.0.0.1");
            params.put("notify_url", "https://lenscabin.com/api/v1/public/pay/wechat/notify");
            params.put("trade_type", "JSAPI");
            params.put("openid", openid);
            String sign = generateSign(params, WX_API_KEY);
            params.put("sign", sign);
            String xml = toXml(params);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_XML);
            HttpEntity<byte[]> request = new HttpEntity<>(xml.getBytes("UTF-8"), headers);
            byte[] respBytes = restTemplate.postForObject(WX_UNIFIED_ORDER_URL, request, byte[].class);
            String response = respBytes != null ? new String(respBytes, "UTF-8") : null;
            if (response == null) return errorResp("微信支付接口无响应");
            Map<String, String> resp = parseXml(response);
            if (!"SUCCESS".equals(resp.get("return_code"))) return errorResp("微信返回错误: " + resp.get("return_msg"));
            if (!"SUCCESS".equals(resp.get("result_code"))) return errorResp("下单失败: " + resp.get("err_code_des"));
            String prepayId = resp.get("prepay_id");
            if (prepayId == null || prepayId.isEmpty()) return errorResp("未获取到prepay_id");
            // 生成 JS-SDK 调起签名（paySign）
            String timeStamp = String.valueOf(System.currentTimeMillis() / 1000);
            String nonceStr2 = generateNonceStr();
            String pkg = "prepay_id=" + prepayId;
            SortedMap<String, String> signParams = new TreeMap<>();
            signParams.put("appId", WX_APPID);
            signParams.put("timeStamp", timeStamp);
            signParams.put("nonceStr", nonceStr2);
            signParams.put("package", pkg);
            signParams.put("signType", "MD5");
            String paySign = generateJsapiPaySign(signParams);
            Map<String, Object> result = new HashMap<>();
            result.put("appId", WX_APPID);
            result.put("timeStamp", timeStamp);
            result.put("nonceStr", nonceStr2);
            result.put("package", pkg);
            result.put("signType", "MD5");
            result.put("paySign", paySign);
            result.put("order_no", orderNo);
            Map<String, Object> responseMap = new HashMap<>();
            responseMap.put("code", 0);
            responseMap.put("data", result);
            responseMap.put("msg", "success");
            return responseMap;
        } catch (Exception e) {
            return errorResp("微信JSAPI异常: " + e.getMessage());
        }
    }

    /** 4) JS-SDK wx.config 签名（jsapi_ticket） */
    @GetMapping("/wechat/jsapi-config")
    public Map<String, Object> wechatJsapiConfig(@RequestParam("url") String url) {
        try {
            String ticket = getJsapiTicket();
            String nonceStr = generateNonceStr();
            String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
            String raw = "jsapi_ticket=" + ticket + "&noncestr=" + nonceStr + "&timestamp=" + timestamp + "&url=" + url;
            String signature = sha1(raw);
            Map<String, Object> result = new HashMap<>();
            result.put("appId", WX_APPID);
            result.put("timestamp", timestamp);
            result.put("nonceStr", nonceStr);
            result.put("signature", signature);
            Map<String, Object> responseMap = new HashMap<>();
            responseMap.put("code", 0);
            responseMap.put("data", result);
            responseMap.put("msg", "success");
            return responseMap;
        } catch (Exception e) {
            return errorResp("JS-SDK签名失败: " + e.getMessage());
        }
    }

    @PostMapping("/pay/alipay")
    public Map<String, Object> alipay(@RequestBody Map<String, Object> data) {
        try {
            String orderNo = data.get("order_no") != null ? data.get("order_no").toString() : "LC" + System.currentTimeMillis();
            int totalFee = data.get("total") != null ? Integer.parseInt(data.get("total").toString()) : 1;
            String totalAmount = String.format("%.2f", totalFee / 100.0);
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            String bizContent = "{\"out_trade_no\":\"" + orderNo + "\",\"total_amount\":\"" + totalAmount + "\",\"subject\":\"LensCabin订单\"}";
            SortedMap<String, String> params = new TreeMap<>();
            params.put("app_id", ALIPAY_APP_ID);
            params.put("method", "alipay.trade.precreate");
            params.put("charset", "utf-8");
            params.put("sign_type", "RSA2");
            params.put("timestamp", timestamp);
            params.put("version", "1.0");
            params.put("notify_url", "https://lenscabin.com/api/v1/public/pay/alipay/notify");
            params.put("biz_content", bizContent);
            String sign = generateAlipaySign(params);
            params.put("sign", sign);
            StringBuilder formData = new StringBuilder();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (formData.length() > 0) formData.append("&");
                formData.append(entry.getKey()).append("=").append(java.net.URLEncoder.encode(entry.getValue(), "UTF-8"));
            }
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            HttpEntity<byte[]> request = new HttpEntity<>(formData.toString().getBytes("UTF-8"), headers);
            byte[] respBytes = restTemplate.postForObject(ALIPAY_GATEWAY, request, byte[].class);
            String response = respBytes != null ? new String(respBytes, "UTF-8") : null;
            if (response == null) return errorResp("支付宝接口无响应");
            com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(response);
            com.fasterxml.jackson.databind.JsonNode respNode = root.path("alipay_trade_precreate_response");
            if (!"10000".equals(respNode.path("code").asText())) return errorResp("支付宝失败: " + respNode.path("sub_msg").asText(respNode.path("msg").asText("未知错误")));
            String qrCode = respNode.path("qr_code").asText();
            if (qrCode.isEmpty()) return errorResp("未获取到支付宝二维码");
            Map<String, Object> result = new HashMap<>();
            result.put("qr_code", qrCode);
            result.put("order_no", orderNo);
            result.put("total_amount", totalAmount);
            Map<String, Object> responseMap = new HashMap<>();
            responseMap.put("code", 0);
            responseMap.put("data", result);
            responseMap.put("msg", "success");
            return responseMap;
        } catch (Exception e) {
            return errorResp("支付宝异常: " + e.getMessage());
        }
    }

    /** 支付宝 H5 手机网站支付（手机浏览器拉起支付宝 App/收银台） */
    @PostMapping("/pay/alipay/h5")
    public Map<String, Object> alipayH5(@RequestBody Map<String, Object> data) {
        try {
            String orderNo = data.get("order_no") != null ? data.get("order_no").toString() : "LC" + System.currentTimeMillis();
            int totalFee = data.get("total") != null ? Integer.parseInt(data.get("total").toString()) : 1;
            String totalAmount = String.format("%.2f", totalFee / 100.0);
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            String bizContent = "{\"out_trade_no\":\"" + orderNo + "\",\"total_amount\":\"" + totalAmount
                    + "\",\"subject\":\"LensCabin订单\",\"product_code\":\"QUICK_WAP_WAY\"}";
            SortedMap<String, String> params = new TreeMap<>();
            params.put("app_id", ALIPAY_APP_ID);
            params.put("method", "alipay.trade.wap.pay");
            params.put("charset", "utf-8");
            params.put("sign_type", "RSA2");
            params.put("timestamp", timestamp);
            params.put("version", "1.0");
            params.put("notify_url", "https://lenscabin.com/api/v1/public/pay/alipay/notify");
            params.put("return_url", "https://lenscabin.com/orders.html?alipay=1");
            params.put("biz_content", bizContent);
            String sign = generateAlipaySign(params);
            params.put("sign", sign);
            // 支付宝 H5 直接构造跳转 URL（网关 GET 拉起收银台）
            StringBuilder payUrl = new StringBuilder(ALIPAY_GATEWAY).append("?charset=utf-8");
            for (Map.Entry<String, String> entry : params.entrySet()) {
                payUrl.append("&").append(entry.getKey()).append("=").append(java.net.URLEncoder.encode(entry.getValue(), "UTF-8"));
            }
            Map<String, Object> result = new HashMap<>();
            result.put("pay_url", payUrl.toString());
            result.put("order_no", orderNo);
            result.put("total_amount", totalAmount);
            Map<String, Object> responseMap = new HashMap<>();
            responseMap.put("code", 0);
            responseMap.put("data", result);
            responseMap.put("msg", "success");
            return responseMap;
        } catch (Exception e) {
            return errorResp("支付宝H5异常: " + e.getMessage());
        }
    }

    @GetMapping("/pay/query")
    public Map<String, Object> queryPay(@RequestParam("order_no") String orderNo, @RequestParam("type") String type) {
        Map<String, Object> result = new HashMap<>();
        boolean paid = isPaidCached(orderNo);
        if (!paid) {
            if ("wechat".equals(type)) {
                paid = queryWechatOrder(orderNo);
            } else if ("alipay".equals(type)) {
                paid = queryAlipayOrder(orderNo);
            }
            if (paid) {
                markPaidCached(orderNo);
                markPaidInDb(orderNo);
            }
        }
        result.put("paid", paid);
        result.put("order_no", orderNo);
        Map<String, Object> resp = new HashMap<>();
        resp.put("code", 0);
        resp.put("data", result);
        return resp;
    }

    /** 缓存命中判定：带 TTL，过期视为未命中（后续会回查第三方，不影响正确性）。 */
    private static boolean isPaidCached(String orderNo) {
        if (orderNo == null || orderNo.isEmpty()) return false;
        Long at = PAID_ORDERS.get(orderNo);
        if (at == null) return false;
        if (System.currentTimeMillis() - at > PAID_CACHE_TTL_MS) {
            PAID_ORDERS.remove(orderNo);
            return false;
        }
        return true;
    }

    /** 写入缓存：超过上限先清过期项，仍满则整体清空。
     *  这里可以激进淘汰 —— 未命中会回查微信/支付宝，淘汰只多一次第三方查询，不会把已支付判成未支付。 */
    private static void markPaidCached(String orderNo) {
        if (orderNo == null || orderNo.isEmpty()) return;
        if (PAID_ORDERS.size() >= PAID_CACHE_MAX && !PAID_ORDERS.containsKey(orderNo)) {
            long now = System.currentTimeMillis();
            PAID_ORDERS.entrySet().removeIf(e -> e.getValue() == null || now - e.getValue() > PAID_CACHE_TTL_MS);
            if (PAID_ORDERS.size() >= PAID_CACHE_MAX) {
                PAID_ORDERS.clear();
            }
        }
        PAID_ORDERS.put(orderNo, System.currentTimeMillis());
    }

    // 支付成功后同步订单状态到数据库
    private void markPaidInDb(String orderNo) {
        try {
            var opt = orderRepo.findByOrderNo(orderNo);
            if (opt.isPresent()) {
                Order o = opt.get();
                o.setStatus("PAID");
                o.setUpdatedAt(LocalDateTime.now());
                orderRepo.save(o);
                System.out.println("[SiteOrder] 订单已支付落库: " + orderNo);
            }
        } catch (Exception e) {
            System.out.println("[SiteOrder] 更新订单状态失败: " + e.getMessage());
        }
    }

    // 主动查微信订单
    private boolean queryWechatOrder(String orderNo) {
        try {
            String nonceStr = generateNonceStr();
            SortedMap<String, String> params = new TreeMap<>();
            params.put("appid", WX_APPID);
            params.put("mch_id", WX_MCH_ID);
            params.put("out_trade_no", orderNo);
            params.put("nonce_str", nonceStr);
            String sign = generateSign(params, WX_API_KEY);
            params.put("sign", sign);
            String xml = toXml(params);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_XML);
            HttpEntity<byte[]> req = new HttpEntity<>(xml.getBytes("UTF-8"), headers);
            byte[] respBytes = restTemplate.postForObject(WX_ORDER_QUERY_URL, req, byte[].class);
            Map<String, String> qr = parseXml(respBytes != null ? new String(respBytes, "UTF-8") : "");
            return "SUCCESS".equals(qr.get("trade_state"));
        } catch (Exception e) {
            return false;
        }
    }

    // 主动查支付宝订单
    private boolean queryAlipayOrder(String orderNo) {
        try {
            String timestamp = new java.text.SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());
            String bizContent = "{\"out_trade_no\":\"" + orderNo + "\"}";
            SortedMap<String, String> params = new TreeMap<>();
            params.put("app_id", ALIPAY_APP_ID);
            params.put("method", "alipay.trade.query");
            params.put("charset", "utf-8");
            params.put("sign_type", "RSA2");
            params.put("timestamp", timestamp);
            params.put("version", "1.0");
            params.put("biz_content", bizContent);
            String sign = generateAlipaySign(params);
            params.put("sign", sign);
            StringBuilder formData = new StringBuilder();
            for (Map.Entry<String, String> entry : params.entrySet()) {
                if (formData.length() > 0) formData.append("&");
                formData.append(entry.getKey()).append("=").append(java.net.URLEncoder.encode(entry.getValue(), "UTF-8"));
            }
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
            HttpEntity<byte[]> req = new HttpEntity<>(formData.toString().getBytes("UTF-8"), headers);
            byte[] respBytes = restTemplate.postForObject(ALIPAY_GATEWAY, req, byte[].class);
            if (respBytes == null) return false;
            com.fasterxml.jackson.databind.JsonNode root = new com.fasterxml.jackson.databind.ObjectMapper().readTree(new String(respBytes, "UTF-8"));
            com.fasterxml.jackson.databind.JsonNode respNode = root.path("alipay_trade_query_response");
            return "TRADE_SUCCESS".equals(respNode.path("trade_status").asText());
        } catch (Exception e) {
            return false;
        }
    }

    private Map<String, Object> errorResp(String msg) {
        Map<String, Object> resp = new HashMap<>();
        resp.put("code", 1);
        resp.put("msg", msg);
        return resp;
    }

    private String generateNonceStr() {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) sb.append(chars.charAt(random.nextInt(chars.length())));
        return sb.toString();
    }

    /** JSAPI 前端调起支付签名（paySign）：appId&timeStamp&nonceStr&package&signType + key MD5 */
    private String generateJsapiPaySign(SortedMap<String, String> signParams) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : signParams.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty()) {
                sb.append(entry.getKey()).append("=").append(entry.getValue()).append("&");
            }
        }
        if (sb.length() > 0) sb.deleteCharAt(sb.length() - 1);
        sb.append("&key=").append(WX_API_KEY);
        return md5(sb.toString()).toUpperCase();
    }

    private String sha1(String input) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-1");
        byte[] digest = md.digest(input.getBytes("UTF-8"));
        StringBuilder hex = new StringBuilder();
        for (byte b : digest) hex.append(String.format("%02x", b));
        return hex.toString();
    }

    /** 获取微信 access_token（带缓存，有效期 7200s） */
    private String getWxAccessToken() throws Exception {
        if (!wxAccessToken.isEmpty() && System.currentTimeMillis() < wxAccessTokenExpire) {
            return wxAccessToken;
        }
        String url = WX_TOKEN_URL + "?grant_type=client_credential&appid=" + WX_APPID + "&secret=" + WX_APP_SECRET;
        String body = restTemplate.getForObject(url, String.class);
        var node = MAPPER.readTree(body);
        String token = node.path("access_token").asText("");
        if (token.isEmpty()) throw new RuntimeException("获取access_token失败: " + node.path("errmsg").asText(""));
        wxAccessToken = token;
        wxAccessTokenExpire = System.currentTimeMillis() + 7000_000L;
        return token;
    }

    /** 获取 jsapi_ticket（带缓存，有效期 7200s） */
    private String getJsapiTicket() throws Exception {
        if (!wxJsapiTicket.isEmpty() && System.currentTimeMillis() < wxJsapiTicketExpire) {
            return wxJsapiTicket;
        }
        String url = WX_JSAPI_TICKET_URL + "?access_token=" + getWxAccessToken() + "&type=jsapi";
        String body = restTemplate.getForObject(url, String.class);
        var node = MAPPER.readTree(body);
        String ticket = node.path("ticket").asText("");
        if (ticket.isEmpty()) throw new RuntimeException("获取jsapi_ticket失败: " + node.path("errmsg").asText(""));
        wxJsapiTicket = ticket;
        wxJsapiTicketExpire = System.currentTimeMillis() + 7000_000L;
        return ticket;
    }

    private String generateSign(SortedMap<String, String> params, String apiKey) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty() && !"sign".equals(entry.getKey())) {
                sb.append(entry.getKey()).append("=").append(entry.getValue()).append("&");
            }
        }
        sb.append("key=").append(apiKey);
        return md5(sb.toString()).toUpperCase();
    }

    private String md5(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("MD5");
            byte[] digest = md.digest(input.getBytes("UTF-8"));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) { throw new RuntimeException(e); }
    }

    private String toXml(Map<String, String> params) {
        StringBuilder sb = new StringBuilder("<xml>");
        for (Map.Entry<String, String> entry : params.entrySet()) {
            sb.append("<").append(entry.getKey()).append(">")
              .append("<![CDATA[").append(entry.getValue() != null ? entry.getValue() : "").append("]]>")
              .append("</").append(entry.getKey()).append(">");
        }
        sb.append("</xml>");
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
        } catch (Exception e) {}
        return result;
    }

    private String generateAlipaySign(SortedMap<String, String> params) throws Exception {
        String privateKeyStr = "MIIEwAIBADANBgkqhkiG9w0BAQEFAASCBKowggSmAgEAAoIBAQC1bVbA+0Y/MIxdcM1i63kaNnBgcuFaqCjeh2kw8gTpAK5oQKCUzWe5NqTHO6rtUz/dXcPGbjD/WTbWztun8hhD12PNO39V3NsATSYxd7CHgEMmEP/6sLVFUzMVio7ERQmHUtTdZWQWOLTOb8NASVtlOTqHg9M16JZ1yJxgOxHg23Yn499Qe2f2XA8ZumbrIefW1grLKSVOlVG4fTiIBpoS9Qz/CiX5CFr9+k4iIiFD/8wumOpCOMg7kY5WqLbwOuN2rOZofKQfMcAkvEQp3X4VSjKhWtm5DnlT9j0NROwT2B2yafMEIUvmVfDHETVporMvXQmLsPO025b/fLx35BGJAgMBAAECggEBALQ0zp8Q9018o2+Mw/UlfzySJj0m3sB1l2KxjcKYIlht3M6gouAqxoQpyrI6iiUBM8ZlhDhs6y43J0lmXrgKuB9qqi8IkgpvPPinqPApuqZcuFXvPNN9AhDB+1PCNNyu1jAcDmN6ele4K5+BU6dfNfDtTz2bqwc453pGsUzEX5W/tYzeWarxBFfl3yKlaxGZ1t7LJzLtj33dJP5xF/Rc5OHLYHCAIHYJ7Y1csVEeBOq1K2J58TuYb4O9/YCf46TxjRVg9uxCtGfclk1bunGq8ZuRaZhSItxA/j90JtILWINZ5vmxYK+o78ptCgvU+djjdsxQtju7lJ34ox1KhTqmKSECgYEA/QlEvB0S4D0pH4kBqdqgL5TMBffAbP2fbZ79ydqz3RuuV2CgpxP1Pfdp/P6uH45XQO40JZHcku7E5C40WiaNjFmvujHOXRpV2UFK56fPC57m1WkUj2IVEpfX40CAK3UnCKP3MjZ3kafXp03OiPtSvfzSja4peCs6FgW7PfitWzMCgYEAt41ZjRARGiv+BZYNWMUbN5xLHrnYBTGreVZqC4VxWFOdJ/cRTlt8PiAqErpgEWfo06UsqIpxXo+J3hsgD6A45PHU8sa8PltnqO8DN2Te5XWG3RJJREYopW9wKCEztMOeIilgr16pUhgfghm3b2+c4blKk3mqBo8Fg8indz2SgFMCgYEAklmXALpMHZgiPdQPOz9w4LROILGAAUnbuRp5LROqbhtBhdYkdR4s/O8pxSNEcInyW2KqlIQ9sFobVOKIcw/TVLbW1XlTIzRFLQf/m+bJ8K2yUwKY2qlfCMb8HbtDpl72+Z9kLQ2lsIAEUgbFiyLZY3tkCIAQCinuSah8+MXo9lMCgYEAtjruQl9GK26rpo4fuBcQe3h/GAU4E4gJjtCdPc0BB8kTiL8A/oNTaTZzrt48TGuWOrGNEdNI1LG7Fbhmbz0J3zq8yT9HWr1Sv+RzlAZgSP0SpN7nwJHK/twRRLYZ6IghshbUd6eKgQeUGI1BkbAE2BEmmh27EQHjXr/Si06k6SMCgYEArfTJMSyQPG/jv8x32trUw6for/S9erHP0mc12P0Cvhj4iYz0GUNUamb18sauWycQESaQ6H38clavM4pezRAy8h7BmtnNMXgvrr8hiopzt0RuwwAOK8rKU0abyM3eC+AASOYVjrtzChqNsDjDue6cMyr8xSwcxNdJnj56SWEwFO8=";
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty() && !"sign".equals(entry.getKey())) {
                sb.append(entry.getKey()).append("=").append(entry.getValue()).append("&");
            }
        }
        if (sb.length() > 0) sb.deleteCharAt(sb.length() - 1);
        byte[] keyBytes = Base64.getDecoder().decode(privateKeyStr);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(keyBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PrivateKey privateKey = keyFactory.generatePrivate(keySpec);
        Signature signature = Signature.getInstance("SHA256withRSA");
        signature.initSign(privateKey);
        signature.update(sb.toString().getBytes("UTF-8"));
        return Base64.getEncoder().encodeToString(signature.sign());
    }
}