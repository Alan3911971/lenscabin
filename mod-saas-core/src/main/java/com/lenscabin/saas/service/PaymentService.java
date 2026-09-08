package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import javax.crypto.Cipher;
import javax.crypto.Mac;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.SecureRandom;
import java.security.Signature;
import java.security.cert.CertificateFactory;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 统一支付服务
 *
 * 微信支付 v3: JSAPI(小程序/公众号) + Native(扫码，返回 code_url)
 * 支付宝: 当面付(precreate，返回二维码) + 手机网页支付
 *
 * 真实模式配置(由 PaymentAutoConfiguration 从 application.yml 的 lenscabin.pay.* 注入):
 *   微信: configWechat(mchId, apiV3Key, appId, mchSerialNo, privateKeyPem, platformCertPem, notifyBaseUrl)
 *        - 商户 API 请求签名: SHA256withRSA(商户私钥 PKCS8 PEM)，Authorization: WECHATPAY2-SHA256-RSA2048
 *        - 回调验签: SHA256withRSA(平台证书) + AES-256-GCM(apiV3Key) 解密回调资源
 *   支付宝: configAlipay(appId, privateKeyPem, publicKeyPem, notifyBaseUrl)
 *        - 请求签名: RSA2 = SHA256withRSA(应用私钥 PKCS8 PEM)
 *        - 回调验签: RSA2(支付宝公钥)
 *
 * 安全降级:
 *   未配置对应 Key 时自动进入 SIM 模拟支付(返回模拟 prepayId/qrCode，query 恒 PAID)，不影响开发和演示流程。
 */
@Service
public class PaymentService {

    private static final Logger log = LoggerFactory.getLogger(PaymentService.class);
    private static final ObjectMapper JSON = new ObjectMapper();
    private static final SecureRandom RANDOM = new SecureRandom();

    // ─── 微信支付配置 ───
    private String wxMchId = "";            // 商户号
    private String wxApiV3Key = "";         // API v3 密钥 (AES-256-GCM 解密回调 + JSAPI paySign HMAC)
    private String wxAppId = "";            // 公众号/小程序 AppID
    private String wxNotifyUrl = "";        // 回调基础地址(公网可达)
    private String wxMchSerialNo = "";      // 商户证书序列号
    private String wxPrivateKeyPem = "";    // 商户私钥 (PKCS8 PEM)
    private String wxPlatformCertPem = "";  // 微信支付平台证书 (X.509 PEM)

    // ─── 支付宝配置 ───
    private String aliAppId = "";
    private String aliPrivateKey = "";      // 应用私钥 (PKCS8 PEM)
    private String aliPublicKey = "";       // 支付宝公钥 (X.509 PEM)
    private String aliNotifyUrl = "";

    private final HttpClient httpClient;

    public PaymentService() {
        this(HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(15)).build());
    }

    /** 包级可见：允许测试注入 mock HttpClient */
    PaymentService(HttpClient httpClient) {
        this.httpClient = httpClient;
    }

    // ════════════════════════════════════════════════════════════════
    // 配置方法
    // ════════════════════════════════════════════════════════════════

    public void configWechat(String mchId, String apiV3Key, String appId, String notifyUrl) {
        this.wxMchId = mchId;
        this.wxApiV3Key = apiV3Key;
        this.wxAppId = appId;
        this.wxNotifyUrl = notifyUrl;
    }

    /** 微信真实模式：额外提供商户证书序列号 + 商户私钥 + 平台证书 */
    public void configWechat(String mchId, String apiV3Key, String appId,
                             String merchantSerialNo, String privateKeyPem, String platformCertPem,
                             String notifyUrl) {
        configWechat(mchId, apiV3Key, appId, notifyUrl);
        this.wxMchSerialNo = merchantSerialNo == null ? "" : merchantSerialNo;
        this.wxPrivateKeyPem = privateKeyPem == null ? "" : privateKeyPem;
        this.wxPlatformCertPem = platformCertPem == null ? "" : platformCertPem;
    }

    public void configAlipay(String appId, String privateKey, String publicKey, String notifyUrl) {
        this.aliAppId = appId;
        this.aliPrivateKey = privateKey;
        this.aliPublicKey = publicKey;
        this.aliNotifyUrl = notifyUrl;
    }

    // ════════════════════════════════════════════════════════════════
    // 统一入口
    // ════════════════════════════════════════════════════════════════

    /**
     * 创建支付订单 -- 统一入口(JSAPI 调起)
     *
     * @param channel WECHAT / ALIPAY
     * @param orderNo 商户订单号
     * @param amount  金额(元)
     * @param desc    商品描述
     * @param openid  微信 openid (JSAPI 必填)
     * @return {success, channel, prepayId/qrCode, orderNo, amount}
     */
    public Map<String, Object> createPayment(String channel, String orderNo,
                                              double amount, String desc, String openid) {
        if ("WECHAT".equalsIgnoreCase(channel)) {
            return createWechatJsapi(orderNo, (int) (amount * 100), desc, openid);
        } else if ("ALIPAY".equalsIgnoreCase(channel)) {
            return createAlipay(orderNo, amount, desc);
        }
        return Map.of("success", false, "error", "不支持的支付渠道: " + channel);
    }

    /**
     * 创建聚合扫码支付 -- 返回收款二维码
     * WECHAT → Native(code_url)，ALIPAY → 当面付(qr_code)。适合门店收银台展示二维码供顾客扫码。
     *
     * @return {success, channel, qrCode, orderNo, amount}
     */
    public Map<String, Object> createQrPayment(String channel, String orderNo,
                                                double amount, String desc) {
        if ("WECHAT".equalsIgnoreCase(channel)) {
            return createWechatNative(orderNo, (int) (amount * 100), desc);
        } else if ("ALIPAY".equalsIgnoreCase(channel)) {
            return createAlipay(orderNo, amount, desc);
        }
        return Map.of("success", false, "error", "不支持的支付渠道: " + channel);
    }

    /**
     * 查询支付状态
     *
     * @param channel WECHAT / ALIPAY
     * @param orderNo 商户订单号
     * @return {channel, orderNo, status, paidAt}
     */
    public Map<String, Object> queryStatus(String channel, String orderNo) {
        if (isWechatConfigured() && "WECHAT".equalsIgnoreCase(channel)) {
            return queryWechatOrder(orderNo);
        }
        if (isAlipayConfigured() && "ALIPAY".equalsIgnoreCase(channel)) {
            return queryAlipayOrder(orderNo);
        }
        log.info("[SIM] Query {} payment for {}", channel, orderNo);
        return Map.of("channel", channel, "orderNo", orderNo,
                "status", "PAID", "paidAt", LocalDateTime.now().toString());
    }

    public boolean isWechatConfigured() { return !wxMchId.isBlank() && !wxApiV3Key.isBlank(); }
    public boolean isAlipayConfigured() { return !aliAppId.isBlank() && !aliPrivateKey.isBlank(); }

    /** 真实微信支付已配置(含商户私钥/证书序列号) */
    public boolean isRealWechatConfigured() {
        return isWechatConfigured() && !wxMchSerialNo.isBlank() && !wxPrivateKeyPem.isBlank();
    }

    /** 真实支付宝已配置(私钥非 SIM 占位) */
    public boolean isRealAlipayConfigured() {
        return isAlipayConfigured() && !aliPrivateKey.startsWith("sim_") && !aliPublicKey.isBlank();
    }

    /** 任意渠道已进入真实支付模式 */
    public boolean isFullyConfigured() { return isRealWechatConfigured() || isRealAlipayConfigured(); }

    // ════════════════════════════════════════════════════════════════
    // 微信支付 v3 JSAPI
    // ════════════════════════════════════════════════════════════════

    private Map<String, Object> createWechatJsapi(String orderNo, int amountFen,
                                                   String desc, String openid) {
        if (!isWechatConfigured()) {
            log.info("[SIM] WeChatPay order: {} amount: {} desc: {}", orderNo, amountFen, desc);
            String simPrepayId = "prepay_sim_" + System.currentTimeMillis();
            return buildWechatResponse(simPrepayId, orderNo, amountFen / 100.0);
        }

        try {
            // 构建请求体
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("appid", wxAppId);
            body.put("mchid", wxMchId);
            body.put("description", desc);
            body.put("out_trade_no", orderNo);
            body.put("notify_url", wxNotifyUrl + "/api/v1/pay/notify/wechat");

            Map<String, Object> amount = new LinkedHashMap<>();
            amount.put("total", amountFen);
            amount.put("currency", "CNY");
            body.put("amount", amount);

            Map<String, String> payer = new LinkedHashMap<>();
            payer.put("openid", openid);
            body.put("payer", payer);

            String requestBody = JSON.writeValueAsString(body);

            // 生成签名
            String method = "POST";
            String urlPath = "/v3/pay/transactions/jsapi";
            String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
            String nonceStr = generateNonceStr();
            String authorization = buildWechatAuthHeader(method, urlPath, timestamp, nonceStr, requestBody);

            // 发送请求
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.mch.weixin.qq.com" + urlPath))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", authorization)
                    .header("User-Agent", "lenscabin-payment/1.0")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());

            if (resp.statusCode() == 200 || resp.statusCode() == 204) {
                Map<String, Object> respBody = JSON.readValue(resp.body(), Map.class);
                String prepayId = (String) respBody.get("prepay_id");
                return buildWechatResponse(prepayId, orderNo, amountFen / 100.0);
            }

            log.warn("WeChat pay failed [{}]: {}", resp.statusCode(), resp.body());
            return Map.of("success", false,
                    "error", "微信支付失败: HTTP " + resp.statusCode(),
                    "detail", resp.body());
        } catch (Exception e) {
            log.error("WeChat pay error", e);
            return Map.of("success", false, "error", "微信支付异常: " + e.getMessage());
        }
    }

    /**
     * 微信支付 v3 Native 扫码支付 → code_url(门店收银台展示二维码)
     */
    private Map<String, Object> createWechatNative(String orderNo, int amountFen, String desc) {
        if (!isWechatConfigured()) {
            log.info("[SIM] WeChatPay Native order: {} amount: {} desc: {}", orderNo, amountFen, desc);
            String simCodeUrl = "weixin://wxpay/bizpayurl?pr=" + generateNonceStr().substring(0, 24);
            return Map.of("success", true, "channel", "WECHAT",
                    "qrCode", simCodeUrl, "orderNo", orderNo, "amount", amountFen / 100.0);
        }

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("appid", wxAppId);
            body.put("mchid", wxMchId);
            body.put("description", desc);
            body.put("out_trade_no", orderNo);
            body.put("notify_url", wxNotifyUrl + "/api/v1/pay/notify/wechat");

            Map<String, Object> amount = new LinkedHashMap<>();
            amount.put("total", amountFen);
            amount.put("currency", "CNY");
            body.put("amount", amount);

            String requestBody = JSON.writeValueAsString(body);

            String urlPath = "/v3/pay/transactions/native";
            String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
            String nonceStr = generateNonceStr();
            String authorization = buildWechatAuthHeader("POST", urlPath, timestamp, nonceStr, requestBody);

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.mch.weixin.qq.com" + urlPath))
                    .header("Content-Type", "application/json")
                    .header("Accept", "application/json")
                    .header("Authorization", authorization)
                    .header("User-Agent", "lenscabin-payment/1.0")
                    .timeout(Duration.ofSeconds(10))
                    .POST(HttpRequest.BodyPublishers.ofString(requestBody))
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());

            if (resp.statusCode() == 200 || resp.statusCode() == 204) {
                Map<String, Object> respBody = JSON.readValue(resp.body(), Map.class);
                String codeUrl = (String) respBody.get("code_url");
                if (codeUrl == null || codeUrl.isBlank()) {
                    log.warn("WeChat native missing code_url: {}", resp.body());
                    return Map.of("success", false, "error", "微信Native未返回code_url", "detail", resp.body());
                }
                return Map.of("success", true, "channel", "WECHAT",
                        "qrCode", codeUrl, "orderNo", orderNo, "amount", amountFen / 100.0);
            }

            log.warn("WeChat native failed [{}]: {}", resp.statusCode(), resp.body());
            return Map.of("success", false,
                    "error", "微信支付失败: HTTP " + resp.statusCode(),
                    "detail", resp.body());
        } catch (Exception e) {
            log.error("WeChat native error", e);
            return Map.of("success", false, "error", "微信支付异常: " + e.getMessage());
        }
    }

    /**
     * 构建微信支付响应（含 JSAPI 调起所需参数）
     */
    private Map<String, Object> buildWechatResponse(String prepayId, String orderNo, double amount) {
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String nonceStr = generateNonceStr();
        String pack = "prepay_id=" + prepayId;
        // SIM模式（未配置密钥）时跳过真实HMAC签名
        String paySign = isWechatConfigured()
                ? hmacSha256(wxAppId + "\n" + timestamp + "\n" + nonceStr + "\n" + pack + "\n", wxApiV3Key)
                : "sim_sign_" + nonceStr;

        Map<String, Object> result = new LinkedHashMap<>();
        result.put("success", true);
        result.put("channel", "WECHAT");
        result.put("prepayId", prepayId);
        result.put("orderNo", orderNo);
        result.put("amount", amount);
        // JSAPI 调起参数（前端调起支付用）
        result.put("appId", wxAppId);
        result.put("timeStamp", timestamp);
        result.put("nonceStr", nonceStr);
        result.put("package", pack);
        result.put("signType", "HMAC-SHA256");
        result.put("paySign", paySign);
        return result;
    }

    /**
     * 微信 v3 Authorization 头：
     *   真实模式: WECHATPAY2-SHA256-RSA2048 mchid=...,serial_no=...,signature=SHA256withRSA(商户私钥)
     *   SIM模式(未配置私钥): HMAC-SHA256(apiV3Key) 占位
     */
    private String buildWechatAuthHeader(String method, String urlPath,
                                          String timestamp, String nonceStr, String body) {
        if (isRealWechatConfigured()) {
            try {
                String message = method + "\n" + urlPath + "\n" + timestamp + "\n" + nonceStr + "\n" + body + "\n";
                String signature = Base64.getEncoder().encodeToString(rsaSha256Sign(message, wxPrivateKeyPem));
                return String.format("WECHATPAY2-SHA256-RSA2048 mchid=\"%s\",nonce_str=\"%s\",timestamp=\"%s\",serial_no=\"%s\",signature=\"%s",
                        wxMchId, nonceStr, timestamp, wxMchSerialNo, signature);
            } catch (Exception e) {
                log.error("WeChat v3 RSA 签名失败", e);
            }
        }
        String message = method + "\n" + urlPath + "\n" + timestamp + "\n" + nonceStr + "\n" + body + "\n";
        return "WECHATPAY2-SHA256-RSA2048 " + hmacSha256(message, wxApiV3Key);
    }

    // ════════════════════════════════════════════════════════════════
    // 微信支付查询
    // ════════════════════════════════════════════════════════════════

    private Map<String, Object> queryWechatOrder(String orderNo) {
        try {
            String urlPath = "/v3/pay/transactions/out-trade-no/" + orderNo +
                    "?mchid=" + wxMchId;
            String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
            String nonceStr = generateNonceStr();
            String authorization = buildWechatAuthHeader("GET", urlPath, timestamp, nonceStr, "");

            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://api.mch.weixin.qq.com" + urlPath))
                    .header("Accept", "application/json")
                    .header("Authorization", authorization)
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                Map<String, Object> data = JSON.readValue(resp.body(), Map.class);
                String tradeState = (String) data.getOrDefault("trade_state", "NOTPAID");
                return Map.of("channel", "WECHAT", "orderNo", orderNo,
                        "status", "SUCCESS".equals(tradeState) ? "PAID" : tradeState);
            }
            return Map.of("channel", "WECHAT", "orderNo", orderNo, "status", "UNKNOWN");
        } catch (Exception e) {
            log.error("WeChat query error", e);
            return Map.of("channel", "WECHAT", "orderNo", orderNo, "status", "ERROR");
        }
    }

    // ════════════════════════════════════════════════════════════════
    // 支付宝
    // ════════════════════════════════════════════════════════════════

    private Map<String, Object> createAlipay(String orderNo, double amount, String desc) {
        if (!isAlipayConfigured()) {
            log.info("[SIM] Alipay order: {} amount: {} desc: {}", orderNo, amount, desc);
            return Map.of("success", true, "channel", "ALIPAY",
                    "qrCode", "alipay_qr_sim_" + System.currentTimeMillis(),
                    "orderNo", orderNo, "amount", amount);
        }
        try {
            // 构建支付宝请求参数
            Map<String, String> params = new LinkedHashMap<>();
            params.put("app_id", aliAppId);
            params.put("method", "alipay.trade.precreate");
            params.put("format", "JSON");
            params.put("charset", "UTF-8");
            params.put("sign_type", "RSA2");
            params.put("timestamp", ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            params.put("version", "1.0");
            params.put("notify_url", aliNotifyUrl + "/api/v1/pay/notify/alipay");

            // 业务参数
            Map<String, Object> bizContent = new LinkedHashMap<>();
            bizContent.put("out_trade_no", orderNo);
            bizContent.put("total_amount", String.format("%.2f", amount));
            bizContent.put("subject", desc);
            params.put("biz_content", JSON.writeValueAsString(bizContent));

            // 生成签名
            String signContent = buildAlipaySignContent(params);
            params.put("sign", rsa2Sign(signContent));

            // 发送请求
            String queryString = buildAlipayQueryString(params);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://openapi.alipay.com/gateway.do?" + queryString))
                    .header("Content-Type", "application/x-www-form-urlencoded;charset=UTF-8")
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());

            if (resp.statusCode() == 200) {
                Map<String, Object> respData = JSON.readValue(resp.body(), Map.class);
                // 支付宝返回格式: { "alipay_trade_precreate_response": { "code": "10000", "qr_code": "..." }, "sign": "..." }
                Map<String, Object> alipayResp = (Map<String, Object>) respData.get("alipay_trade_precreate_response");
                if (alipayResp != null && "10000".equals(alipayResp.get("code"))) {
                    String qrCode = (String) alipayResp.get("qr_code");
                    return Map.of("success", true, "channel", "ALIPAY",
                            "qrCode", qrCode, "orderNo", orderNo, "amount", amount);
                }
                String errMsg = alipayResp != null ? String.valueOf(alipayResp.get("sub_msg")) : resp.body();
                return Map.of("success", false, "error", "支付宝失败: " + errMsg);
            }
            return Map.of("success", false, "error", "支付宝请求失败: HTTP " + resp.statusCode());
        } catch (Exception e) {
            log.error("Alipay error", e);
            return Map.of("success", false, "error", "支付宝异常: " + e.getMessage());
        }
    }

    private Map<String, Object> queryAlipayOrder(String orderNo) {
        try {
            Map<String, String> params = new LinkedHashMap<>();
            params.put("app_id", aliAppId);
            params.put("method", "alipay.trade.query");
            params.put("format", "JSON");
            params.put("charset", "UTF-8");
            params.put("sign_type", "RSA2");
            params.put("timestamp", ZonedDateTime.now(ZoneId.of("Asia/Shanghai"))
                    .format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
            params.put("version", "1.0");

            Map<String, Object> bizContent = new LinkedHashMap<>();
            bizContent.put("out_trade_no", orderNo);
            params.put("biz_content", JSON.writeValueAsString(bizContent));

            String signContent = buildAlipaySignContent(params);
            params.put("sign", rsa2Sign(signContent));

            String queryString = buildAlipayQueryString(params);
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create("https://openapi.alipay.com/gateway.do?" + queryString))
                    .timeout(Duration.ofSeconds(10))
                    .GET()
                    .build();

            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            if (resp.statusCode() == 200) {
                Map<String, Object> respData = JSON.readValue(resp.body(), Map.class);
                Map<String, Object> alipayResp = (Map<String, Object>) respData.get("alipay_trade_query_response");
                if (alipayResp != null) {
                    String tradeStatus = (String) alipayResp.get("trade_status");
                    boolean paid = "TRADE_SUCCESS".equals(tradeStatus) || "TRADE_FINISHED".equals(tradeStatus);
                    return Map.of("channel", "ALIPAY", "orderNo", orderNo,
                            "status", paid ? "PAID" : tradeStatus);
                }
            }
            return Map.of("channel", "ALIPAY", "orderNo", orderNo, "status", "UNKNOWN");
        } catch (Exception e) {
            log.error("Alipay query error", e);
            return Map.of("channel", "ALIPAY", "orderNo", orderNo, "status", "ERROR");
        }
    }

    // ════════════════════════════════════════════════════════════════
    // 回调验签 / 解密
    // ════════════════════════════════════════════════════════════════

    /**
     * 微信支付回调验签：SHA256withRSA(平台证书) 验签 "timestamp\nnonce\nbody\n"
     * 未配置平台证书时返回 false(不应放行)。
     */
    public boolean verifyWechatNotify(String timestamp, String nonce, String body, String signature) {
        if (wxPlatformCertPem == null || wxPlatformCertPem.isBlank()) {
            log.warn("微信平台证书未配置，拒绝回调");
            return false;
        }
        try {
            return rsaSha256Verify(timestamp + "\n" + nonce + "\n" + body + "\n", signature, wxPlatformCertPem);
        } catch (Exception e) {
            log.error("微信回调验签失败", e);
            return false;
        }
    }

    /**
     * 解密微信回调 resource.ciphertext (AES-256-GCM, key=apiV3Key)
     */
    public String decryptWechatResource(String ciphertextB64, String nonce, String associatedData) {
        try {
            return decryptAesGcm(ciphertextB64, nonce, associatedData, wxApiV3Key);
        } catch (Exception e) {
            log.error("微信回调解密失败", e);
            return null;
        }
    }

    /**
     * 支付宝异步回调验签 (RSA2)：除 sign/sign_type 外按 key 升序拼接后 RSA2 验证
     */
    public boolean verifyAlipayNotify(Map<String, String> params, String sign) {
        if (aliPublicKey == null || aliPublicKey.isBlank()) {
            log.warn("支付宝公钥未配置，拒绝回调");
            return false;
        }
        try {
            String signContent = buildAlipaySignContent(params);
            return rsaSha256Verify(signContent, sign, aliPublicKey);
        } catch (Exception e) {
            log.error("支付宝回调验签失败", e);
            return false;
        }
    }

    // ════════════════════════════════════════════════════════════════
    // 工具方法
    // ════════════════════════════════════════════════════════════════

    private String hmacSha256(String data, String key) {
        try {
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(key.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] raw = mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : raw) hex.append(String.format("%02x", b));
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException("HMAC-SHA256 签名失败", e);
        }
    }

    /**
     * RSA2 签名 (SHA256withRSA)。未配置真实私钥时返回 SIM 占位，保证开发/演示流程可用。
     */
    private String rsa2Sign(String content) {
        if (aliPrivateKey != null && !aliPrivateKey.isBlank() && !aliPrivateKey.startsWith("sim_")) {
            try {
                return Base64.getEncoder().encodeToString(rsaSha256Sign(content, aliPrivateKey));
            } catch (Exception e) {
                log.error("Alipay RSA2 签名失败", e);
                return "";
            }
        }
        // SIM 占位(支付宝 sandbox 或开发流程)
        log.debug("[SIM] RSA2 sign for content length: {}", content.length());
        return "sim_rsa2_sign_" + hmacSha256(content, aliPrivateKey.isEmpty() ? "sim_key" : aliPrivateKey);
    }

    /**
     * 构建支付宝签名原文：去除 sign/sign_type，URL 解码后拼接 key=value&...
     */
    private String buildAlipaySignContent(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        params.entrySet().stream()
                .filter(e -> !"sign".equals(e.getKey()))
                .filter(e -> !"sign_type".equals(e.getKey()))
                .filter(e -> e.getValue() != null && !e.getValue().isBlank())
                .sorted(Map.Entry.comparingByKey())
                .forEach(e -> sb.append(e.getKey()).append("=").append(e.getValue()).append("&"));
        if (sb.length() > 0) sb.setLength(sb.length() - 1);
        return sb.toString();
    }

    private String buildAlipayQueryString(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        params.forEach((key, value) -> {
            if (sb.length() > 0) sb.append("&");
            sb.append(URLEncoder.encode(key, StandardCharsets.UTF_8))
              .append("=")
              .append(URLEncoder.encode(value, StandardCharsets.UTF_8));
        });
        return sb.toString();
    }

    // ─── RSA / AES 工具 ───

    /** SHA256withRSA 签名 */
    private byte[] rsaSha256Sign(String content, String privateKeyPem) throws Exception {
        PrivateKey key = loadPrivateKey(privateKeyPem);
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initSign(key);
        sig.update(content.getBytes(StandardCharsets.UTF_8));
        return sig.sign();
    }

    /** SHA256withRSA 验签 */
    private boolean rsaSha256Verify(String content, String signatureB64, String publicKeyPem) throws Exception {
        PublicKey key = loadPublicKey(publicKeyPem);
        Signature sig = Signature.getInstance("SHA256withRSA");
        sig.initVerify(key);
        sig.update(content.getBytes(StandardCharsets.UTF_8));
        return sig.verify(Base64.getDecoder().decode(signatureB64));
    }

    /** AES-256-GCM 解密(微信 v3 回调资源解密) */
    private String decryptAesGcm(String ciphertextB64, String nonce, String associatedData, String apiV3Key)
            throws Exception {
        byte[] ciphertext = Base64.getDecoder().decode(ciphertextB64);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        SecretKeySpec key = new SecretKeySpec(apiV3Key.getBytes(StandardCharsets.UTF_8), "AES");
        GCMParameterSpec spec = new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8));
        cipher.init(Cipher.DECRYPT_MODE, key, spec);
        if (associatedData != null && !associatedData.isBlank()) {
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        }
        return new String(cipher.doFinal(ciphertext), StandardCharsets.UTF_8);
    }

    private PrivateKey loadPrivateKey(String pem) throws Exception {
        byte[] der = Base64.getMimeDecoder().decode(stripPem(pem));
        return KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
    }

    private PublicKey loadPublicKey(String pem) throws Exception {
        try {
            // 优先按 X.509 证书解析(微信平台证书)
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            return cf.generateCertificate(new ByteArrayInputStream(pem.getBytes(StandardCharsets.UTF_8)))
                    .getPublicKey();
        } catch (Exception certErr) {
            // 退回裸公钥(支付宝公钥 BEGIN PUBLIC KEY)
            byte[] der = Base64.getMimeDecoder().decode(stripPem(pem));
            return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
        }
    }

    /** 去除 PEM 头部/尾部行，仅保留 Base64 主体 */
    private String stripPem(String pem) {
        return pem.replaceAll("-----BEGIN [A-Z ]+-----", "")
                  .replaceAll("-----END [A-Z ]+-----", "")
                  .replaceAll("\\s", "");
    }

    private String generateNonceStr() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        StringBuilder sb = new StringBuilder();
        for (byte b : bytes) sb.append(String.format("%02x", b));
        return sb.toString();
    }
}
