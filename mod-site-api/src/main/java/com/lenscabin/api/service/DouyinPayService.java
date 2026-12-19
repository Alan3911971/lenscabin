package com.lenscabin.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 抖音小程序支付（担保交易 ecpay v1）
 *
 * <p>链路：后端 create_order 拿 order_id + order_token → 前端 tt.pay(orderInfo, service:5) 拉起抖音收银台
 * → 抖音回调 notify_url → 我们验签并把订单置 PAID。</p>
 *
 * <p><b>前置条件</b>：抖音开放平台「支付设置」里开通担保交易，拿到
 * <code>app.douyin.pay.salt</code>（支付密钥 SALT，用于请求签名）与
 * <code>app.douyin.pay.token</code>（Token 令牌，用于回调验签）。未配 SALT 时
 * {@link #isConfigured()} 为 false，调用方继续走「抖音支付未开通、到店/客服付款」的降级，
 * <b>不会伪造支付成功</b>。</p>
 *
 * <p><b>请求签名</b>（官方 ecpay v1 规则，与微信的 k=v 不同）：过滤掉 sign / app_id / thirdparty_id / prod_id，
 * 其余非空字段只取「值」，与 SALT 一起做字典序排序，用 {@code &} 连接，取 MD5 小写。</p>
 *
 * <p><b>回调验签</b>：回调体为 {timestamp, nonce, msg, msg_signature, type}，
 * 签名 = SHA1( 字典序排序后的 [token, timestamp, nonce, msg] 直接拼接 )。</p>
 */
@Service
public class DouyinPayService {

    private static final Logger log = LoggerFactory.getLogger(DouyinPayService.class);

    /** 抖音担保交易预下单 */
    private static final String CREATE_ORDER_URL = "https://developer.toutiao.com/api/apps/ecpay/v1/create_order";

    private final HttpClient httpClient;
    private final ObjectMapper json = new ObjectMapper();

    @Value("${app.douyin.appid:}")
    private String appId;

    /** 支付密钥 SALT：请求签名用 */
    @Value("${app.douyin.pay.salt:}")
    private String salt;

    /** Token 令牌：回调验签用（支付设置页的「Token(令牌)」，与 SALT 不是同一个值） */
    @Value("${app.douyin.pay.token:}")
    private String notifyToken;

    public DouyinPayService() {
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /** appid + SALT 齐全才算可收款（商户号由担保交易自动打到小程序主体绑定的收款账户，接口无此参数） */
    public boolean isConfigured() {
        return notBlank(appId) && notBlank(salt);
    }

    /**
     * 生成预支付订单
     *
     * @param outOrderNo      开发者侧订单号（用我们的 orderNo，回调按它找回订单）
     * @param subject         标题（≤42 字符）
     * @param body            描述（≤42 字符）
     * @param totalAmountFen  金额，单位「分」，[1, 10000000000]
     * @param notifyUrl       支付结果回调地址（https）
     * @param validSeconds    订单有效期（秒），[300, 172800]
     * @return {order_id, order_token} —— 前端 tt.pay 直接用
     */
    public Map<String, Object> createOrder(String outOrderNo, String subject, String body,
                                           int totalAmountFen, String notifyUrl, int validSeconds) throws Exception {
        if (!isConfigured()) {
            throw new IllegalStateException("抖音支付未配置 SALT");
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("app_id", appId);
        payload.put("out_order_no", outOrderNo);
        payload.put("total_amount", totalAmountFen);   // 抖音要求数字类型，单位分
        payload.put("subject", subject);
        payload.put("body", body);
        payload.put("valid_time", validSeconds);
        if (notBlank(notifyUrl)) {
            payload.put("notify_url", notifyUrl);
        }
        payload.put("sign", signPayload(payload));

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(CREATE_ORDER_URL))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        String respText = resp.body();
        if (resp.statusCode() != 200) {
            log.error("[DouyinPay] create_order HTTP {} resp={}", resp.statusCode(), respText);
            throw new IllegalStateException("抖音支付下单失败: HTTP " + resp.statusCode());
        }
        JsonNode tree = json.readTree(respText);
        int errNo = tree.has("err_no") ? tree.get("err_no").asInt() : tree.path("errcode").asInt(-1);
        if (errNo != 0) {
            String tips = tree.path("err_tips").asText(tree.path("errmsg").asText("未知错误"));
            log.error("[DouyinPay] create_order 失败 err_no={} tips={}", errNo, tips);
            throw new IllegalStateException("抖音支付下单失败: " + tips);
        }
        JsonNode data = tree.path("data");
        String orderId = data.path("order_id").asText("");
        String orderToken = data.path("order_token").asText("");
        if (orderId.isBlank() || orderToken.isBlank()) {
            log.error("[DouyinPay] create_order 返回缺字段 resp={}", respText);
            throw new IllegalStateException("抖音支付下单失败: 返回缺少 order_id / order_token");
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("order_id", orderId);
        r.put("order_token", orderToken);
        return r;
    }

    /**
     * 请求签名：过滤 sign / app_id / thirdparty_id / prod_id，其余非空字段「值」+ SALT 排序后用 & 连接，MD5 小写
     */
    private String signPayload(Map<String, Object> payload) throws Exception {
        List<String> vals = new ArrayList<>();
        for (Map.Entry<String, Object> e : payload.entrySet()) {
            String k = e.getKey();
            if ("sign".equals(k) || "app_id".equals(k) || "thirdparty_id".equals(k) || "prod_id".equals(k)) {
                continue;
            }
            String v = e.getValue() == null ? "" : String.valueOf(e.getValue()).trim();
            if (v.isEmpty() || "null".equals(v)) {
                continue;
            }
            vals.add(v);
        }
        vals.add(salt);
        Collections.sort(vals);
        return md5(String.join("&", vals));
    }

    /**
     * 回调验签：SHA1( 排序后 [token, timestamp, nonce, msg] 直接拼接) 与 msg_signature 比对（忽略大小写）。
     * Token 未配置时回退用 SALT 尝试（部分账号后台只给一个密钥），并打一次告警。
     */
    public boolean verifyNotify(String timestamp, String nonce, String msg, String signature) {
        if (timestamp == null || nonce == null || msg == null || signature == null
                || timestamp.isBlank() || nonce.isBlank() || msg.isBlank() || signature.isBlank()) {
            return false;
        }
        String token = notifyToken;
        if (!notBlank(token)) {
            if (!notBlank(salt)) return false;
            log.warn("[DouyinPay] 未配置 app.douyin.pay.token，回调验签回退使用 SALT");
            token = salt;
        }
        try {
            List<String> arr = new ArrayList<>(Arrays.asList(token, timestamp, nonce, msg));
            Collections.sort(arr);
            return sha1(String.join("", arr)).equalsIgnoreCase(signature);
        } catch (Exception e) {
            log.warn("[DouyinPay] 验签异常 {}", e.getMessage());
            return false;
        }
    }

    private String md5(String input) throws Exception {
        return hex(MessageDigest.getInstance("MD5").digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    private String sha1(String input) throws Exception {
        return hex(MessageDigest.getInstance("SHA-1").digest(input.getBytes(StandardCharsets.UTF_8)));
    }

    private static String hex(byte[] digest) {
        StringBuilder sb = new StringBuilder();
        for (byte b : digest) sb.append(String.format("%02x", b));
        return sb.toString();
    }

    private static boolean notBlank(String s) {
        return s != null && !s.isBlank();
    }
}
