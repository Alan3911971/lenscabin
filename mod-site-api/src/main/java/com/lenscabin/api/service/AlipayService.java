package com.lenscabin.api.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SitePayConfig;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SitePayConfigRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Cipher;
import javax.crypto.spec.SecretKeySpec;
import javax.crypto.spec.GCMParameterSpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/**
 * 支付宝当面付服务
 * - Native扫码支付预下单 (alipay.trade.precreate)
 * - 订单查询 (alipay.trade.query)
 * - 回调验签
 */
@Service
public class AlipayService {
    private static final Logger log = LoggerFactory.getLogger(AlipayService.class);
    private static final String ALIPAY_GATEWAY = "https://openapi.alipay.com/gateway.do?charset=UTF-8";
    private static final String FORMAT = "JSON";
    private static final String CHARSET = "UTF-8";
    private static final String SIGN_TYPE = "RSA2";

    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    private final SitePayConfigRepository payConfigRepo;
    private final PaymentRecordRepository payRecordRepo;
    private final SpectacleOrderRepository orderRepo;

    public AlipayService(SitePayConfigRepository payConfigRepo,
                         PaymentRecordRepository payRecordRepo,
                         SpectacleOrderRepository orderRepo) {
        this.payConfigRepo = payConfigRepo;
        this.payRecordRepo = payRecordRepo;
        this.orderRepo = orderRepo;
    }

    /**
     * 创建支付宝Native扫码支付订单 → 返回QR码URL
     */
    public PaymentRecord createNativePayment(Long siteId, Long orderId, String notifyDomain) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数 siteId=" + siteId));

        if (cfg.getAliPrivateKey() == null || cfg.getAliPrivateKey().isBlank()) {
            throw new RuntimeException("支付宝应用私钥未配置");
        }

        SpectacleOrder order = orderRepo.findById(orderId)
                .orElseThrow(() -> new RuntimeException("订单不存在 id=" + orderId));

        String outTradeNo = "ALI" + orderId + "_" + System.currentTimeMillis() % 100000;

        // 拼接业务参数
        ObjectNode bizContent = mapper.createObjectNode();
        bizContent.put("out_trade_no", outTradeNo);
        bizContent.put("total_amount", order.getTotalAmount().setScale(2, java.math.RoundingMode.HALF_UP).toString());
        bizContent.put("subject", "LensCabin配镜订单#" + orderId);
        bizContent.put("body", "LensCabin眼镜定制");

        // 组装公共参数
        Map<String, String> params = new TreeMap<>();
        params.put("app_id", cfg.getAliAppId() != null ? cfg.getAliAppId() : "2021006180608782");
        params.put("method", "alipay.trade.precreate");
        params.put("format", FORMAT);
        params.put("charset", CHARSET);
        params.put("sign_type", SIGN_TYPE);
        params.put("timestamp", LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")));
        params.put("version", "1.0");
        params.put("notify_url", "https://" + notifyDomain + "/api/payment/alipay/notify");
        params.put("biz_content", mapper.writeValueAsString(bizContent));

        // 签名
        String signContent = buildSignString(params);
        String sign = signWithRSA2(signContent, cfg.getAliPrivateKey());
        params.put("sign", sign);

        // 发送请求
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_FORM_URLENCODED);

        StringBuilder formBody = new StringBuilder();
        for (Map.Entry<String, String> e : params.entrySet()) {
            if (formBody.length() > 0) formBody.append("&");
            formBody.append(e.getKey()).append("=").append(urlEncode(e.getValue()));
        }

        ResponseEntity<String> resp = rest.exchange(ALIPAY_GATEWAY, HttpMethod.POST,
                new HttpEntity<>(formBody.toString(), headers), String.class);

        JsonNode root = mapper.readTree(resp.getBody());
        JsonNode precreateResp = root.get("alipay_trade_precreate_response");
        if (precreateResp == null) {
            throw new RuntimeException("支付宝返回异常: " + resp.getBody());
        }

        String code = precreateResp.get("code").asText();
        if ("10000".equals(code)) {
            String qrCode = precreateResp.get("qr_code").asText();
            log.info("支付宝预下单成功 outTradeNo={}", outTradeNo);

            PaymentRecord record = new PaymentRecord();
            record.setSiteId(siteId);
            record.setOrderId(orderId);
            record.setOutTradeNo(outTradeNo);
            record.setPlatform("ALIPAY");
            record.setAmount(order.getTotalAmount());
            record.setDescription("LensCabin配镜订单#" + orderId);
            record.setStatus("CREATED");
            record.setCodeUrl(qrCode);
            record.setNotifyHost(notifyDomain);
            return payRecordRepo.save(record);
        } else {
            String msg = precreateResp.has("sub_msg") ? precreateResp.get("sub_msg").asText() : precreateResp.get("msg").asText();
            throw new RuntimeException("支付宝下单失败: " + code + " " + msg);
        }
    }

    /** 回调验签并更新订单状态 */
    public PaymentRecord handleNotify(Map<String, String> params, Long siteId) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数"));

        // 取签名
        String receivedSign = params.remove("sign");
        String signType = params.remove("sign_type");

        // 验签
        String signContent = buildSignString(new TreeMap<>(params));
        if (!verifySignWithRSA2(signContent, receivedSign, cfg.getAliPublicKey())) {
            log.error("支付宝回调验签失败");
            throw new SecurityException("支付宝回调验签失败");
        }

        String tradeStatus = params.get("trade_status");
        String outTradeNo = params.get("out_trade_no");
        String tradeNo = params.get("trade_no");
        String totalAmount = params.get("total_amount");

        Optional<PaymentRecord> opt = payRecordRepo.findByOutTradeNo(outTradeNo);
        if (opt.isPresent() && "TRADE_SUCCESS".equals(tradeStatus)) {
            PaymentRecord record = opt.get();
            record.setStatus("PAID");
            record.setTransactionId(tradeNo);
            record.setPaidAt(LocalDateTime.now());
            record.setNotifyRaw(mapper.writeValueAsString(params));
            payRecordRepo.save(record);

            orderRepo.findById(record.getOrderId()).ifPresent(order -> {
                order.setStatus("PAID");
                orderRepo.save(order);
            });
            log.info("支付宝回调: 订单{}已支付 tradeNo={}", record.getOrderId(), tradeNo);
            return record;
        }
        return null;
    }

    public String queryOrder(Long siteId, String outTradeNo) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId).orElseThrow();

        ObjectNode bizContent = mapper.createObjectNode();
        bizContent.put("out_trade_no", outTradeNo);

        Map<String, String> params = new TreeMap<>();
        params.put("app_id", cfg.getAliAppId() != null ? cfg.getAliAppId() : "2021006180608782");
        params.put("method", "alipay.trade.query");
        params.put("format", FORMAT);
        params.put("charset", CHARSET);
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
        return resp.getBody();
    }

    /**
     * 支付宝退款
     * @param siteId 站点ID
     * @param outTradeNo 商户订单号
     * @param refundAmount 退款金额（元）
     * @param refundReason 退款原因
     * @param outRequestNo 退款请求号（唯一标识一次退款）
     * @return 支付宝退款响应
     */
    public String refund(Long siteId, String outTradeNo, BigDecimal refundAmount, String refundReason, String outRequestNo) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数 siteId=" + siteId));

        if (cfg.getAliPrivateKey() == null || cfg.getAliPrivateKey().isBlank()) {
            throw new RuntimeException("支付宝应用私钥未配置");
        }

        ObjectNode bizContent = mapper.createObjectNode();
        bizContent.put("out_trade_no", outTradeNo);
        bizContent.put("refund_amount", refundAmount.setScale(2, java.math.RoundingMode.HALF_UP).toString());
        if (refundReason != null && !refundReason.isBlank()) {
            bizContent.put("refund_reason", refundReason);
        }
        bizContent.put("out_request_no", outRequestNo);

        Map<String, String> params = new TreeMap<>();
        params.put("app_id", cfg.getAliAppId() != null ? cfg.getAliAppId() : "");
        params.put("method", "alipay.trade.refund");
        params.put("format", FORMAT);
        params.put("charset", CHARSET);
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
        
        log.info("支付宝退款请求 outTradeNo={} amount={} response={}", outTradeNo, refundAmount, resp.getBody());
        return resp.getBody();
    }

    // ====== RSA2 签名 ======

    private String signWithRSA2(String content, String privateKeyPEM) throws Exception {
        PrivateKey privateKey = loadPrivateKey(privateKeyPEM);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(content.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sign.sign());
    }

    private boolean verifySignWithRSA2(String content, String b64Sign, String publicKeyPEM) throws Exception {
        PublicKey pubKey = loadPublicKey(publicKeyPEM);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initVerify(pubKey);
        sign.update(content.getBytes(StandardCharsets.UTF_8));
        return sign.verify(Base64.getDecoder().decode(b64Sign));
    }

    // ====== 密钥加载 ======

    private PrivateKey loadPrivateKey(String pem) throws Exception {
        String content = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s", "");

        byte[] keyBytes = Base64.getDecoder().decode(content);
        try {
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return kf.generatePrivate(spec);
        } catch (Exception e) {
            // PKCS#1 fallback
            java.security.spec.RSAPrivateCrtKeySpec spec = parsePKCS1(keyBytes);
            return KeyFactory.getInstance("RSA").generatePrivate(spec);
        }
    }

    private PublicKey loadPublicKey(String pem) throws Exception {
        // 支付宝公钥是单行base64，带 -----BEGIN PUBLIC KEY-----
        String content = pem;
        if (pem.contains("BEGIN PUBLIC KEY")) {
            content = pem.replace("-----BEGIN PUBLIC KEY-----", "").replace("-----END PUBLIC KEY-----", "");
        }
        content = content.replaceAll("\\s", "");
        byte[] keyBytes = Base64.getDecoder().decode(content);
        X509EncodedKeySpec spec = new X509EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance("RSA").generatePublic(spec);
    }

    // ====== 工具方法 ======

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
            String encoded = java.net.URLEncoder.encode(value, StandardCharsets.UTF_8);
            // Alipay spec: %20 not +, uppercase hex, keep * ~
            return encoded.replace("+", "%20")
                    .replace("*", "%2A")
                    .replace("%7E", "~");
        } catch (Exception e) {
            return value;
        }
    }

    /** PKCS#1 解码 */
    private java.security.spec.RSAPrivateCrtKeySpec parsePKCS1(byte[] der) throws Exception {
        java.io.DataInputStream dis = new java.io.DataInputStream(new java.io.ByteArrayInputStream(der));
        dis.readByte(); // 0x30 SEQUENCE
        readLength(dis);
        readInteger(dis); // version
        java.math.BigInteger modulus = readInteger(dis);
        java.math.BigInteger publicExp = readInteger(dis);
        java.math.BigInteger privateExp = readInteger(dis);
        java.math.BigInteger primeP = readInteger(dis);
        java.math.BigInteger primeQ = readInteger(dis);
        java.math.BigInteger primeExpP = readInteger(dis);
        java.math.BigInteger primeExpQ = readInteger(dis);
        java.math.BigInteger crtCoef = readInteger(dis);
        return new java.security.spec.RSAPrivateCrtKeySpec(modulus, publicExp, privateExp, primeP, primeQ, primeExpP, primeExpQ, crtCoef);
    }

    private int readLength(java.io.DataInputStream dis) throws Exception {
        dis.readByte();
        int b = dis.readByte() & 0xff;
        if (b >= 0x80) {
            int n = b & 0x7f;
            b = 0;
            for (int i = 0; i < n; i++) b = (b << 8) | (dis.readByte() & 0xff);
        }
        return b;
    }

    private java.math.BigInteger readInteger(java.io.DataInputStream dis) throws Exception {
        dis.readByte();
        int len = dis.readByte() & 0xff;
        if (len >= 0x80) {
            int n = len & 0x7f;
            len = 0;
            for (int i = 0; i < n; i++) len = (len << 8) | (dis.readByte() & 0xff);
        }
        byte[] val = new byte[len];
        dis.readFully(val);
        return new java.math.BigInteger(1, val);
    }
}
