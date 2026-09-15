package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SitePayConfig;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SitePayConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import javax.net.ssl.*;
import java.io.FileInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 退款服务 - 支持微信支付和支付宝退款
 */
@Service
public class RefundService {
    private static final Logger log = LoggerFactory.getLogger(RefundService.class);
    private static final String WX_API = "https://api.mch.weixin.qq.com";
    private static final String ALIPAY_GATEWAY = "https://openapi.alipay.com/gateway.do?charset=UTF-8";
    private static final String SIGN_TYPE = "RSA2";

    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    private final SitePayConfigRepository payConfigRepo;
    private final PaymentRecordRepository payRecordRepo;

    public RefundService(SitePayConfigRepository payConfigRepo,
                         PaymentRecordRepository payRecordRepo) {
        this.payConfigRepo = payConfigRepo;
        this.payRecordRepo = payRecordRepo;
    }

    /**
     * 执行退款
     * @param siteId 站点ID
     * @param outTradeNo 商户订单号
     * @param refundAmount 退款金额（元）
     * @param totalAmount 订单总金额（元）
     * @param reason 退款原因
     * @param refundNo 退款单号（唯一）
     * @param platform 支付平台（WECHAT/ALIPAY）
     * @return 退款结果，包含退款单号等信息
     */
    public RefundResult refund(Long siteId, String outTradeNo, BigDecimal refundAmount,
                               BigDecimal totalAmount, String reason, String refundNo, String platform) {
        try {
            if ("WECHAT".equalsIgnoreCase(platform)) {
                return wechatRefund(siteId, outTradeNo, refundAmount, totalAmount, reason, refundNo);
            } else if ("ALIPAY".equalsIgnoreCase(platform)) {
                return alipayRefund(siteId, outTradeNo, refundAmount, reason, refundNo);
            } else {
                return RefundResult.fail("不支持的支付平台: " + platform);
            }
        } catch (Exception e) {
            log.error("退款失败 outTradeNo={} platform={} error={}", outTradeNo, platform, e.getMessage(), e);
            return RefundResult.fail("退款异常: " + e.getMessage());
        }
    }

    /**
     * 微信支付退款（APIv3）
     */
    private RefundResult wechatRefund(Long siteId, String outTradeNo, BigDecimal refundAmount,
                                      BigDecimal totalAmount, String reason, String refundNo) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数 siteId=" + siteId));

        String path = "/v3/refund/domestic/refunds";
        ObjectNode body = mapper.createObjectNode();
        body.put("out_trade_no", outTradeNo);
        body.put("out_refund_no", refundNo);
        if (reason != null && !reason.isBlank()) {
            body.put("reason", reason);
        }
        ObjectNode amount = body.putObject("amount");
        amount.put("refund", refundAmount.multiply(BigDecimal.valueOf(100)).intValue());
        amount.put("total", totalAmount.multiply(BigDecimal.valueOf(100)).intValue());
        amount.put("currency", "CNY");

        String bodyStr = mapper.writeValueAsString(body);

        // 微信退款需要双向TLS认证，直接使用HttpsURLConnection确保证书生效
        // 从PKCS12证书中提取私钥和序列号，确保签名与证书匹配
        CertInfo certInfo = loadCertInfo(cfg);
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String nonceStr = UUID.randomUUID().toString().replace("-", "");
        String message = "POST\n" + path + "\n" + timestamp + "\n" + nonceStr + "\n" + bodyStr + "\n";
        String signature = signWithPrivateKey(message, certInfo.privateKey);
        String authorization = "WECHATPAY2-SHA256-RSA2048 " +
                "mchid=\"" + cfg.getWxMchid() + "\"," +
                "nonce_str=\"" + nonceStr + "\"," +
                "signature=\"" + signature + "\"," +
                "timestamp=\"" + timestamp + "\"," +
                "serial_no=\"" + certInfo.serialNo + "\"";

        log.info("微信退款签名: mchid={}, serialNo={}, certPath={}", cfg.getWxMchid(), certInfo.serialNo, certInfo.certPath);

        SSLContext sslContext = certInfo.sslContext;
        java.net.URL url = new java.net.URL(WX_API + path);
        javax.net.ssl.HttpsURLConnection conn = (javax.net.ssl.HttpsURLConnection) url.openConnection();
        conn.setSSLSocketFactory(sslContext.getSocketFactory());
        conn.setHostnameVerifier((hostname, session) -> true);
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(10000);
        conn.setReadTimeout(30000);
        conn.setRequestProperty("Content-Type", "application/json");
        conn.setRequestProperty("Accept", "application/json");
        conn.setRequestProperty("Authorization", authorization);

        try (java.io.OutputStream os = conn.getOutputStream()) {
            os.write(bodyStr.getBytes(StandardCharsets.UTF_8));
        }

        int responseCode = conn.getResponseCode();
        String responseBody;
        try (java.io.InputStream is = (responseCode >= 400) ? conn.getErrorStream() : conn.getInputStream()) {
            responseBody = new String(is.readAllBytes(), StandardCharsets.UTF_8);
        }
        log.info("微信退款响应 code={}, body={}", responseCode, responseBody);

        if (responseCode == 200 && responseBody != null) {
            JsonNode result = mapper.readTree(responseBody);
            String refundId = result.has("refund_id") ? result.get("refund_id").asText() : null;
            String status = result.has("status") ? result.get("status").asText() : null;
            if ("SUCCESS".equals(status) || refundId != null) {
                return RefundResult.success(refundId != null ? refundId : refundNo);
            } else {
                return RefundResult.fail("微信退款失败: " + responseBody);
            }
        }
        return RefundResult.fail("微信退款HTTP错误: " + responseCode + ", body: " + responseBody);
    }

    /**
     * 支付宝退款
     */
    private RefundResult alipayRefund(Long siteId, String outTradeNo, BigDecimal refundAmount,
                                      String reason, String refundNo) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数 siteId=" + siteId));

        if (cfg.getAliPrivateKey() == null || cfg.getAliPrivateKey().isBlank()) {
            throw new RuntimeException("支付宝应用私钥未配置");
        }

        ObjectNode bizContent = mapper.createObjectNode();
        bizContent.put("out_trade_no", outTradeNo);
        bizContent.put("refund_amount", refundAmount.setScale(2, java.math.RoundingMode.HALF_UP).toString());
        if (reason != null && !reason.isBlank()) {
            bizContent.put("refund_reason", reason);
        }
        bizContent.put("out_request_no", refundNo);

        Map<String, String> params = new TreeMap<>();
        params.put("app_id", cfg.getAliAppId() != null ? cfg.getAliAppId() : "");
        params.put("method", "alipay.trade.refund");
        params.put("format", "JSON");
        params.put("charset", "UTF-8");
        params.put("sign_type", SIGN_TYPE);
        params.put("timestamp", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        params.put("version", "1.0");
        params.put("biz_content", mapper.writeValueAsString(bizContent));

        String signContent = buildSignString(params);
        params.put("sign", signWithRSA2(signContent, cfg.getAliPrivateKey()));

        StringBuilder formBody = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (formBody.length() > 0) formBody.append("&");
            formBody.append(e.getKey()).append("=").append(urlEncode(e.getValue()));
        }

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);
        ResponseEntity<String> resp = rest.exchange(ALIPAY_GATEWAY, HttpMethod.POST,
                new HttpEntity<>(formBody.toString(), headers), String.class);

        log.info("支付宝退款响应: {}", resp.getBody());

        if (resp.getStatusCode() == HttpStatus.OK && resp.getBody() != null) {
            JsonNode root = mapper.readTree(resp.getBody());
            JsonNode refundResp = root.get("alipay_trade_refund_response");
            if (refundResp != null) {
                String code = refundResp.has("code") ? refundResp.get("code").asText() : null;
                String tradeNo = refundResp.has("trade_no") ? refundResp.get("trade_no").asText() : null;
                if ("10000".equals(code)) {
                    return RefundResult.success(tradeNo != null ? tradeNo : refundNo);
                } else {
                    String msg = refundResp.has("sub_msg") ? refundResp.get("sub_msg").asText()
                            : (refundResp.has("msg") ? refundResp.get("msg").asText() : "未知错误");
                    return RefundResult.fail("支付宝退款失败: " + msg);
                }
            }
        }
        return RefundResult.fail("支付宝退款HTTP错误: " + resp.getStatusCode());
    }

    // ====== 微信支付签名 ======

    private HttpHeaders buildWechatHeaders(SitePayConfig cfg, String method, String path, String body) throws Exception {
        String timestamp = String.valueOf(System.currentTimeMillis() / 1000);
        String nonceStr = UUID.randomUUID().toString().replace("-", "");
        String message = method + "\n" + path + "\n" + timestamp + "\n" + nonceStr + "\n" + body + "\n";
        String signature = signWithRSA(message, cfg.getWxPrivateKey());

        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", "WECHATPAY2-SHA256-RSA2048 " +
                "mchid=\"" + cfg.getWxMchid() + "\"," +
                "nonce_str=\"" + nonceStr + "\"," +
                "signature=\"" + signature + "\"," +
                "timestamp=\"" + timestamp + "\"," +
                "serial_no=\"" + cfg.getWxSerialNo() + "\"");
        headers.set("Accept", "application/json");
        return headers;
    }

    /**
     * 创建微信支付双向TLS认证的SSLContext
     * 使用商户证书（PKCS12格式，密码为商户号）
     */
    private SSLContext buildWechatSslContext(SitePayConfig cfg) throws Exception {
        // 优先使用配置的证书路径，否则使用默认路径
        String certPath = cfg.getWxCertPath();
        if (certPath == null || certPath.isBlank()) {
            certPath = "/opt/lenscabin/certs/apiclient_cert.p12";
        }
        // 如果配置的是pem路径，尝试使用同目录下的p12文件
        if (certPath.endsWith(".pem")) {
            String p12Path = certPath.replace(".pem", ".p12");
            java.io.File p12File = new java.io.File(p12Path);
            if (p12File.exists()) {
                certPath = p12Path;
            }
        }

        log.info("加载微信支付商户证书: {}, 商户号: {}", certPath, cfg.getWxMchid());

        // 加载PKCS12证书，密码为商户号
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(certPath)) {
            keyStore.load(fis, cfg.getWxMchid().toCharArray());
        }
        log.info("商户证书加载成功，证书别名: {}", Collections.list(keyStore.aliases()));

        // 创建KeyManagerFactory
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, cfg.getWxMchid().toCharArray());

        // 创建信任管理器（信任所有证书，避免微信服务器证书验证问题）
        TrustManager[] trustAllCerts = new TrustManager[]{
            new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                public void checkServerTrusted(X509Certificate[] certs, String authType) {}
            }
        };

        // 创建SSLContext
        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), trustAllCerts, new SecureRandom());
        return sslContext;
    }

    /**
     * 证书信息：从PKCS12证书中提取私钥、序列号和SSLContext
     */
    private static class CertInfo {
        PrivateKey privateKey;
        String serialNo;
        String certPath;
        SSLContext sslContext;
    }

    /**
     * 从PKCS12证书中加载私钥、序列号和SSLContext
     * 确保签名私钥与证书匹配
     */
    private CertInfo loadCertInfo(SitePayConfig cfg) throws Exception {
        String certPath = cfg.getWxCertPath();
        if (certPath == null || certPath.isBlank()) {
            certPath = "/opt/lenscabin/certs/apiclient_cert.p12";
        }
        if (certPath.endsWith(".pem")) {
            String p12Path = certPath.replace(".pem", ".p12");
            if (new java.io.File(p12Path).exists()) {
                certPath = p12Path;
            }
        }

        log.info("加载微信支付商户证书(签名+SSL): {}", certPath);

        // 加载PKCS12证书
        KeyStore keyStore = KeyStore.getInstance("PKCS12");
        try (FileInputStream fis = new FileInputStream(certPath)) {
            keyStore.load(fis, cfg.getWxMchid().toCharArray());
        }

        // 提取私钥
        String alias = Collections.list(keyStore.aliases()).get(0);
        PrivateKey privateKey = (PrivateKey) keyStore.getKey(alias, cfg.getWxMchid().toCharArray());

        // 提取证书序列号
        X509Certificate cert = (X509Certificate) keyStore.getCertificate(alias);
        String serialNo = cert.getSerialNumber().toString(16).toUpperCase();

        log.info("证书加载成功: alias={}, serialNo={}", alias, serialNo);

        // 创建SSLContext
        KeyManagerFactory kmf = KeyManagerFactory.getInstance(KeyManagerFactory.getDefaultAlgorithm());
        kmf.init(keyStore, cfg.getWxMchid().toCharArray());

        TrustManager[] trustAllCerts = new TrustManager[]{
            new X509TrustManager() {
                public X509Certificate[] getAcceptedIssuers() { return new X509Certificate[0]; }
                public void checkClientTrusted(X509Certificate[] certs, String authType) {}
                public void checkServerTrusted(X509Certificate[] certs, String authType) {}
            }
        };

        SSLContext sslContext = SSLContext.getInstance("TLS");
        sslContext.init(kmf.getKeyManagers(), trustAllCerts, new SecureRandom());

        CertInfo info = new CertInfo();
        info.privateKey = privateKey;
        info.serialNo = serialNo;
        info.certPath = certPath;
        info.sslContext = sslContext;
        return info;
    }

    /**
     * 使用PrivateKey对象签名
     */
    private String signWithPrivateKey(String content, PrivateKey privateKey) throws Exception {
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(content.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sign.sign());
    }

    private String signWithRSA(String content, String privateKeyPEM) throws Exception {
        PrivateKey privateKey = loadPrivateKey(privateKeyPEM);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(content.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sign.sign());
    }

    // ====== 支付宝签名 ======

    private String signWithRSA2(String content, String privateKeyPEM) throws Exception {
        PrivateKey privateKey = loadPrivateKey(privateKeyPEM);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(content.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sign.sign());
    }

    private String buildSignString(Map<String, String> params) {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (e.getValue() == null || e.getValue().isEmpty()) continue;
            if (sb.length() > 0) sb.append("&");
            sb.append(e.getKey()).append("=").append(e.getValue());
        }
        return sb.toString();
    }

    private String urlEncode(String value) {
        try {
            return java.net.URLEncoder.encode(value, "UTF-8");
        } catch (Exception e) {
            return value;
        }
    }

    private PrivateKey loadPrivateKey(String privateKeyPEM) throws Exception {
        String key = privateKeyPEM
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] keyBytes = Base64.getDecoder().decode(key);
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance("RSA").generatePrivate(spec);
    }

    /**
     * 退款结果
     */
    public static class RefundResult {
        private boolean success;
        private String refundTransactionId;
        private String message;

        public static RefundResult success(String refundTransactionId) {
            RefundResult r = new RefundResult();
            r.success = true;
            r.refundTransactionId = refundTransactionId;
            r.message = "退款成功";
            return r;
        }

        public static RefundResult fail(String message) {
            RefundResult r = new RefundResult();
            r.success = false;
            r.message = message;
            return r;
        }

        public boolean isSuccess() { return success; }
        public String getRefundTransactionId() { return refundTransactionId; }
        public String getMessage() { return message; }
    }
}
