package com.lenscabin.api.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SitePayConfig;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SitePayConfigRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPrivateCrtKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.time.Instant;
import java.util.Base64;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 微信支付 APIv3 服务
 * - Native扫码支付下单
 * - 签名生成/验证
 * - 回调处理
 */
@Service("siteWechatPayService")
public class WechatPayService {
    private static final Logger log = LoggerFactory.getLogger(WechatPayService.class);
    private static final String WX_API = "https://api.mch.weixin.qq.com";
    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    private final SitePayConfigRepository payConfigRepo;
    private final StoreWechatConfigRepository storeWechatConfigRepo;
    private final PaymentRecordRepository payRecordRepo;
    private final SpectacleOrderRepository orderRepo;
    private final OrderRepository siteOrderRepo;
    // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：好友首次购买 → 分享人得 ¥30 券
    private final com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger;

    public WechatPayService(SitePayConfigRepository payConfigRepo,
                           StoreWechatConfigRepository storeWechatConfigRepo,
                           PaymentRecordRepository payRecordRepo,
                           SpectacleOrderRepository orderRepo,
                           OrderRepository siteOrderRepo,
                           com.lenscabin.saas.service.SharePurchaseRewardTrigger sharePurchaseRewardTrigger) {
        this.payConfigRepo = payConfigRepo;
        this.storeWechatConfigRepo = storeWechatConfigRepo;
        this.payRecordRepo = payRecordRepo;
        this.orderRepo = orderRepo;
        this.siteOrderRepo = siteOrderRepo;
        this.sharePurchaseRewardTrigger = sharePurchaseRewardTrigger;
    }

    /**
     * 创建Native支付订单 → 返回QR码URL
     */
    public PaymentRecord createNativePayment(Long siteId, Long orderId, String notifyDomain) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数 siteId=" + siteId));

        SpectacleOrder order = orderRepo.findById(orderId)
                .orElseThrow(() -> new RuntimeException("订单不存在 id=" + orderId));

        String outTradeNo = "WX" + orderId + "_" + System.currentTimeMillis() % 100000;

        ObjectNode body = mapper.createObjectNode();
        body.put("appid", cfg.getWxAppId());
        body.put("mchid", cfg.getWxMchid());
        body.put("description", "LensCabin配镜订单#" + orderId);
        body.put("out_trade_no", outTradeNo);
        body.put("notify_url", "https://" + notifyDomain + "/api/payment/wechat/notify");
        ObjectNode amount = body.putObject("amount");
        amount.put("total", order.getTotalAmount().multiply(BigDecimal.valueOf(100)).intValue());
        amount.put("currency", "CNY");

        String bodyStr = mapper.writeValueAsString(body);
        String url = WX_API + "/v3/pay/transactions/native";

        HttpHeaders headers = buildHeaders(cfg, "POST", "/v3/pay/transactions/native", bodyStr);
        ResponseEntity<String> resp = rest.exchange(url, HttpMethod.POST, new HttpEntity<>(bodyStr, headers), String.class);

        if (resp.getStatusCode() == HttpStatus.OK && resp.getBody() != null) {
            ObjectNode result = (ObjectNode) mapper.readTree(resp.getBody());
            String codeUrl = result.get("code_url").asText();
            log.info("微信Native下单成功 outTradeNo={} codeUrl={}", outTradeNo, codeUrl);

            PaymentRecord record = new PaymentRecord();
            record.setSiteId(siteId);
            record.setOrderId(orderId);
            record.setOutTradeNo(outTradeNo);
            record.setPlatform("WECHAT");
            record.setAmount(order.getTotalAmount());
            record.setDescription("LensCabin配镜订单#" + orderId);
            record.setStatus("CREATED");
            record.setCodeUrl(codeUrl);
            record.setNotifyHost(notifyDomain);
            return payRecordRepo.save(record);
        } else {
            log.error("微信下单失败: status={} body={}", resp.getStatusCode(), resp.getBody());
            throw new RuntimeException("微信下单失败: " + resp.getBody());
        }
    }

    private final ConcurrentHashMap<String, PublicKey> platformCertCache = new ConcurrentHashMap<>();

    /**
     * 处理支付回调通知
     */
    public void handleNotify(HttpServletRequest request, String body, Long siteId) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数"));

        // 从请求头获取回调签名信息
        String serialNo = request.getHeader("Wechatpay-Serial");
        String signature = request.getHeader("Wechatpay-Signature");
        String timestamp = request.getHeader("Wechatpay-Timestamp");
        String nonce = request.getHeader("Wechatpay-Nonce");

        if (serialNo == null || signature == null || timestamp == null || nonce == null) {
            throw new SecurityException("回调请求缺少签名头");
        }

        String signed = timestamp + "\n" + nonce + "\n" + body + "\n";
        // 验签失败不直接丢弃回调：商户号切换公钥模式后平台证书接口不可用时，
        // 回退为主动查单核实（见下方 !signatureVerified 分支），避免丢单
        boolean signatureVerified;
        try {
            signatureVerified = verifyCallbackSignature(cfg, serialNo, signed, signature);
            if (!signatureVerified) {
                log.error("微信回调签名验证失败 serialNo={}", serialNo);
            }
        } catch (Exception e) {
            log.warn("微信回调平台证书验签不可用 serialNo={} 原因={}，回退为主动查单核实", serialNo, e.getMessage());
            signatureVerified = false;
        }

        // 解密通知
        ObjectNode notify = (ObjectNode) mapper.readTree(body);
        ObjectNode resource = (ObjectNode) notify.get("resource");
        String ciphertext = resource.get("ciphertext").asText();
        String nonce2 = resource.get("nonce").asText();
        String associatedData = resource.get("associated_data").asText();
        String plainText = decryptAES256GCM(ciphertext, cfg.getWxApiV3Key(), nonce2, associatedData);

        ObjectNode payResult = (ObjectNode) mapper.readTree(plainText);
        String outTradeNo = payResult.get("out_trade_no").asText();
        String transactionId = payResult.get("transaction_id").asText();
        String tradeState = payResult.get("trade_state").asText();

        long queriedTotalCents = -1;
        if (!signatureVerified) {
            // 平台证书不可用（商户号已切换公钥模式）时的安全回退：
            // 不信任回调报文，用商户私钥签名直接调用微信查单接口核实
            try {
                ObjectNode queried = (ObjectNode) mapper.readTree(queryOrder(siteId, outTradeNo));
                if (!"SUCCESS".equals(queried.path("trade_state").asText(""))) {
                    log.warn("微信回调验签不可用且查单状态非SUCCESS outTradeNo={} state={}，忽略",
                            outTradeNo, queried.path("trade_state").asText(""));
                    return;
                }
                tradeState = "SUCCESS";
                if (queried.hasNonNull("transaction_id")) {
                    transactionId = queried.get("transaction_id").asText();
                }
                queriedTotalCents = queried.path("amount").path("total").asLong(-1);
                log.info("微信回调经查单核实支付成功 outTradeNo={} transactionId={}", outTradeNo, transactionId);
            } catch (Exception e) {
                log.error("微信回调验签不可用且查单核实失败 outTradeNo={}", outTradeNo, e);
                throw e; // 返回FAIL让微信继续重试回调
            }
        }

        Optional<PaymentRecord> optRecord = payRecordRepo.findByOutTradeNo(outTradeNo);
        final String txnIdFinal = transactionId; // lambda 引用需 effectively final
        if (optRecord.isPresent()) {
            PaymentRecord record = optRecord.get();
            if ("SUCCESS".equals(tradeState)) {
                // 金额核对（分）：查单结果与本地支付流水必须一致，防止伪造/串单
                long expectedCents = record.getAmount().multiply(BigDecimal.valueOf(100)).longValue();
                if (queriedTotalCents >= 0 && queriedTotalCents != expectedCents) {
                    log.error("微信回调金额不一致 outTradeNo={} 期望={}分 实查={}分，拒绝落库",
                            outTradeNo, expectedCents, queriedTotalCents);
                    return;
                }
                record.setStatus("PAID");
                record.setTransactionId(txnIdFinal);
                record.setPaidAt(java.time.LocalDateTime.now());
                record.setNotifyRaw(plainText);
                payRecordRepo.save(record);

                // 更新后台订单（SpectacleOrder）
                orderRepo.findById(record.getOrderId()).ifPresent(order -> {
                    order.setStatus("PAID");
                    order.setPayTime(java.time.LocalDateTime.now());
                    orderRepo.save(order);
                    log.info("微信支付回调: 后台订单{}已支付", order.getOrderNo());

                    // 同步更新前台订单（Order），通过orderNo关联
                    siteOrderRepo.findByOrderNo(order.getOrderNo()).ifPresent(siteOrder -> {
                        siteOrder.setStatus("PAID");
                        siteOrder.setTransactionId(txnIdFinal);
                        siteOrder.setPayTime(java.time.LocalDateTime.now());
                        siteOrderRepo.save(siteOrder);
                        log.info("微信支付回调: 前台订单{}已支付 transactionId={}", siteOrder.getOrderNo(), txnIdFinal);

                        // 2026-11-17（LC-SHARE-FIRSTBUY-1117）：好友首次购买 → 分享人得 ¥30 券。
                        // 放在订单落库之后：只有钱到账才算「购买成功」，未付款不发券。
                        sharePurchaseRewardTrigger.onOrderPaid(order.getId(), siteOrder.getOrderNo());
                    });
                });
            }
        }
    }

    public String queryOrder(Long siteId, String outTradeNo) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId).orElseThrow();
        String path = "/v3/pay/transactions/out-trade-no/" + outTradeNo + "?mchid=" + cfg.getWxMchid();
        HttpHeaders headers = buildHeaders(cfg, "GET", path, "");
        ResponseEntity<String> resp = rest.exchange(WX_API + path, HttpMethod.GET, new HttpEntity<>(null, headers), String.class);
        return resp.getBody();
    }

    /**
     * 微信支付退款（APIv3）
     * 注意：微信支付退款接口需要商户证书双向TLS认证，需确保SSLContext已配置商户证书
     * @param siteId 站点ID
     * @param outTradeNo 商户订单号
     * @param outRefundNo 商户退款单号
     * @param reason 退款原因
     * @param refundAmount 退款金额（分）
     * @param totalAmount 订单总金额（分）
     * @return 微信退款响应
     */
    public String refund(Long siteId, String outTradeNo, String outRefundNo, String reason, int refundAmount, int totalAmount) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("站点未配置支付参数 siteId=" + siteId));

        String path = "/v3/refund/domestic/refunds";
        ObjectNode body = mapper.createObjectNode();
        body.put("out_trade_no", outTradeNo);
        body.put("out_refund_no", outRefundNo);
        if (reason != null && !reason.isBlank()) {
            body.put("reason", reason);
        }
        ObjectNode amount = body.putObject("amount");
        amount.put("refund", refundAmount);
        amount.put("total", totalAmount);
        amount.put("currency", "CNY");

        String bodyStr = mapper.writeValueAsString(body);
        HttpHeaders headers = buildHeaders(cfg, "POST", path, bodyStr);
        headers.setContentType(MediaType.APPLICATION_JSON);

        ResponseEntity<String> resp = rest.exchange(WX_API + path, HttpMethod.POST,
                new HttpEntity<>(bodyStr, headers), String.class);
        
        log.info("微信退款请求 outTradeNo={} outRefundNo={} amount={} response={}", outTradeNo, outRefundNo, refundAmount, resp.getBody());
        return resp.getBody();
    }

    // ====== 回调验签（使用微信平台证书公钥）======

    private boolean verifyCallbackSignature(SitePayConfig cfg, String serialNo, String message, String signature) throws Exception {
        PublicKey wxPubKey = getPlatformPublicKey(cfg, serialNo);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initVerify(wxPubKey);
        sign.update(message.getBytes(StandardCharsets.UTF_8));
        return sign.verify(Base64.getDecoder().decode(signature));
    }

    /** 从微信下载平台证书并提取公钥，带缓存 */
    private PublicKey getPlatformPublicKey(SitePayConfig cfg, String serialNo) throws Exception {
        // 缓存命中
        if (platformCertCache.containsKey(serialNo)) {
            return platformCertCache.get(serialNo);
        }
        // 下载平台证书列表
        String path = "/v3/certificates";
        String url = WX_API + path;
        HttpHeaders headers = buildHeaders(cfg, "GET", path, "");
        ResponseEntity<String> resp = rest.exchange(url, HttpMethod.GET, new HttpEntity<>(null, headers), String.class);

        if (resp.getStatusCode() != HttpStatus.OK || resp.getBody() == null) {
            throw new RuntimeException("下载微信平台证书失败: " + resp.getStatusCode());
        }

        ObjectNode certsResp = (ObjectNode) mapper.readTree(resp.getBody());
        for (var node : certsResp.get("data")) {
            ObjectNode certNode = (ObjectNode) node;
            String certSerialNo = certNode.get("serial_no").asText();
            String certPem = certNode.get("encrypt_certificate").get("ciphertext").asText();
            String certNonce = certNode.get("encrypt_certificate").get("nonce").asText();
            String certAad = certNode.get("encrypt_certificate").get("associated_data").asText();

            // 解密证书内容
            String decryptedCert = decryptAES256GCM(certPem, cfg.getWxApiV3Key(), certNonce, certAad);
            // 解析X509证书提取公钥
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) cf.generateCertificate(
                    new java.io.ByteArrayInputStream(decryptedCert.getBytes(StandardCharsets.UTF_8)));
            PublicKey pubKey = cert.getPublicKey();
            platformCertCache.put(certSerialNo, pubKey);
            log.info("缓存微信平台证书 serialNo={}", certSerialNo);
        }
        PublicKey result = platformCertCache.get(serialNo);
        if (result == null) {
            throw new SecurityException("未找到序列号对应平台证书 serialNo=" + serialNo);
        }
        return result;
    }

    // ====== 签名工具 ======

    private HttpHeaders buildHeaders(SitePayConfig cfg, String method, String path, String body) throws Exception {
        String timestamp = String.valueOf(Instant.now().getEpochSecond());
        String nonce = UUID.randomUUID().toString().replace("-", "").substring(0, 32);
        String message = method + "\n" + path + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
        String signature = sign(message, cfg.getWxPrivateKey());

        String auth = "WECHATPAY2-SHA256-RSA2048 mchid=\"" + cfg.getWxMchid()
                + "\",nonce_str=\"" + nonce + "\",timestamp=\"" + timestamp
                + "\",serial_no=\"" + cfg.getWxSerialNo() + "\",signature=\"" + signature + "\"";

        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        headers.set("Authorization", auth);
        headers.set("Accept", "application/json");
        return headers;
    }

    private String sign(String message, String privateKeyPEM) throws Exception {
        PrivateKey privateKey = loadPrivateKey(privateKeyPEM);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(message.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sign.sign());
    }

    private boolean verifySignature(String message, String signature, String privateKeyPEM) throws Exception {
        PrivateKey privateKey = loadPrivateKey(privateKeyPEM);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(privateKey);
        sign.update(message.getBytes(StandardCharsets.UTF_8));
        // 用本机私钥签名后验签，仅用于调试；生产回调验签请用 verifyCallbackSignature
        return sign.verify(Base64.getDecoder().decode(signature));
    }

    /**
     * 加载商户私钥（兼容 PKCS#1 和 PKCS#8 格式）
     */
    private PrivateKey loadPrivateKey(String pem) throws Exception {
        String content = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s", "");

        byte[] keyBytes = Base64.getDecoder().decode(content);

        // 尝试 PKCS#8 格式
        try {
            PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return kf.generatePrivate(spec);
        } catch (Exception e) {
            // PKCS#1 格式：用 RSAPrivateCrtKeySpec 转换
            java.security.spec.RSAPrivateCrtKeySpec spec = parsePKCS1(keyBytes);
            KeyFactory kf = KeyFactory.getInstance("RSA");
            return kf.generatePrivate(spec);
        }
    }

    /** PKCS#1 RSA私钥DER解码为 RSAPrivateCrtKeySpec */
    private java.security.spec.RSAPrivateCrtKeySpec parsePKCS1(byte[] der) throws Exception {
        java.io.DataInputStream dis = new java.io.DataInputStream(new java.io.ByteArrayInputStream(der));
        dis.readByte(); // 0x30 SEQUENCE
        readLength(dis); // sequence length
        readInteger(dis); // version (skip)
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
        dis.readByte(); // tag
        int b = dis.readByte() & 0xff;
        if (b >= 0x80) {
            int numBytes = b & 0x7f;
            b = 0;
            for (int i = 0; i < numBytes; i++) b = (b << 8) | (dis.readByte() & 0xff);
        }
        return b;
    }

    private java.math.BigInteger readInteger(java.io.DataInputStream dis) throws Exception {
        dis.readByte(); // tag 0x02
        int len = dis.readByte() & 0xff;
        if (len >= 0x80) {
            int numBytes = len & 0x7f;
            len = 0;
            for (int i = 0; i < numBytes; i++) len = (len << 8) | (dis.readByte() & 0xff);
        }
        byte[] val = new byte[len];
        dis.readFully(val);
        return new java.math.BigInteger(1, val);
    }

    private String decryptAES256GCM(String ciphertext, String apiV3Key, String nonce, String associatedData) throws Exception {
        byte[] keyBytes = apiV3Key.getBytes(StandardCharsets.UTF_8);
        SecretKeySpec key = new SecretKeySpec(keyBytes, "AES");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(128, nonce.getBytes(StandardCharsets.UTF_8));

        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, key, gcmSpec);
        if (associatedData != null && !associatedData.isEmpty()) {
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        }

        byte[] encrypted = Base64.getDecoder().decode(ciphertext);
        byte[] decrypted = cipher.doFinal(encrypted);
        return new String(decrypted, StandardCharsets.UTF_8);
    }

    /**
     * 创建小程序 JSAPI 支付单（APIv3 /v3/pay/transactions/jsapi）
     * 返回小程序 wx.requestPayment 调起参数（appId/timeStamp/nonceStr/package/signType/paySign）
     *
     * @param siteId    站点ID
     * @param orderId   后台订单ID（SpectacleOrder）
     * @param openid    小程序 jscode2session 获取的微信 openid
     * @param miniAppId 小程序 appid（与 openid 匹配；为空则回退站点配置的 wxAppId）
     */
    public Map<String, Object> createJsapiPayment(Long siteId, Long orderId, String openid, String miniAppId) throws Exception {
        // 从门店微信配置表读取支付配置
        StoreWechatConfig storeCfg = storeWechatConfigRepo.findByStoreId(1L)
                .orElseThrow(() -> new RuntimeException("门店未配置支付参数"));
        
        // 构造 SitePayConfig 对象
        SitePayConfig cfg = new SitePayConfig();
        cfg.setWxMchid(storeCfg.getPayMchId());
        cfg.setWxSerialNo("4A8227312757948199629244DC34D7C478CBD7C0"); // 商户API证书序列号
        cfg.setWxApiV3Key(storeCfg.getPayApiV3Key());
        
        // 从 wechat_pay_config 表读取私钥
        SitePayConfig oldCfg = payConfigRepo.findBySiteId(siteId).orElse(null);
        if (oldCfg != null) {
            cfg.setWxPrivateKey(oldCfg.getWxPrivateKey());
        }
        
        SpectacleOrder order = orderRepo.findById(orderId)
                .orElseThrow(() -> new RuntimeException("订单不存在 id=" + orderId));

        String appid = (miniAppId != null && !miniAppId.isBlank()) ? miniAppId : storeCfg.getMiniAppId();
        String outTradeNo = "MP" + orderId + "_" + System.currentTimeMillis() % 100000;

        ObjectNode body = mapper.createObjectNode();
        body.put("appid", appid);
        body.put("mchid", cfg.getWxMchid());
        body.put("description", "LensCabin配镜订单#" + orderId);
        body.put("out_trade_no", outTradeNo);
        body.put("notify_url", "https://lenscabin.com/api/payment/wechat/notify");
        ObjectNode amount = body.putObject("amount");
        amount.put("total", order.getTotalAmount().multiply(BigDecimal.valueOf(100)).intValue());
        amount.put("currency", "CNY");
        ObjectNode payer = body.putObject("payer");
        payer.put("openid", openid);

        String bodyStr = mapper.writeValueAsString(body);
        String path = "/v3/pay/transactions/jsapi";
        HttpHeaders headers = buildHeaders(cfg, "POST", path, bodyStr);

        ResponseEntity<String> resp = rest.exchange(WX_API + path, HttpMethod.POST,
                new HttpEntity<>(bodyStr, headers), String.class);

        if (resp.getStatusCode() != HttpStatus.OK || resp.getBody() == null) {
            log.error("微信JSAPI下单失败: status={} body={}", resp.getStatusCode(), resp.getBody());
            throw new RuntimeException("微信JSAPI下单失败: " + resp.getBody());
        }

        ObjectNode result = (ObjectNode) mapper.readTree(resp.getBody());
        String prepayId = result.get("prepay_id").asText();
        log.info("微信JSAPI下单成功 outTradeNo={} prepayId={}", outTradeNo, prepayId);

        // 落支付记录（供回调按 out_trade_no 关联更新订单）
        PaymentRecord record = new PaymentRecord();
        record.setSiteId(siteId);
        record.setOrderId(orderId);
        record.setOutTradeNo(outTradeNo);
        record.setPlatform("WECHAT");
        record.setAmount(order.getTotalAmount());
        record.setDescription("LensCabin配镜订单#" + orderId);
        record.setStatus("CREATED");
        record.setNotifyHost("lenscabin.com");
        payRecordRepo.save(record);

        // 生成小程序 wx.requestPayment 调起参数（APIv3 签名串: appId\ntimeStamp\nonceStr\npackage\n）
        String timeStamp = String.valueOf(Instant.now().getEpochSecond());
        String nonceStr = UUID.randomUUID().toString().replace("-", "").substring(0, 32);
        String pkg = "prepay_id=" + prepayId;
        String signMessage = appid + "\n" + timeStamp + "\n" + nonceStr + "\n" + pkg + "\n";
        String paySign = sign(signMessage, cfg.getWxPrivateKey());

        Map<String, Object> payParams = new HashMap<>();
        payParams.put("appId", appid);
        payParams.put("timeStamp", timeStamp);
        payParams.put("nonceStr", nonceStr);
        payParams.put("package", pkg);
        payParams.put("signType", "RSA");
        payParams.put("paySign", paySign);
        return payParams;
    }
}
