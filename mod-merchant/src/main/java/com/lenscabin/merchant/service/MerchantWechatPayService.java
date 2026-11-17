package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.SitePayConfig;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SitePayConfigRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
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
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 商家后台 微信支付 APIv3（Native 扫码收款）
 * - 按订单生成付款二维码
 * - 支付回调验签解密，更新订单为已支付
 */
@Service("merchantWxPayServiceNew")
public class MerchantWechatPayService {
    private static final Logger log = LoggerFactory.getLogger(MerchantWechatPayService.class);
    private static final String WX_API = "https://api.mch.weixin.qq.com";
    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();

    private final SitePayConfigRepository payConfigRepo;
    private final PaymentRecordRepository payRecordRepo;
    private final SpectacleOrderRepository orderRepo;
    /**
     * AI 开单草稿仓库（2026-10-22 闭环新增）：支付成功后把来源草稿推到 PAID。
     * <p>此前草稿永远停在 CONFIRMED —— 回调只更新 SpectacleOrder，
     * {@code findByFormalOrderId} 这个当初就备好的查询从未被调用。</p>
     * 用 @Autowired(required=false) 而非构造注入：mod-ai-agent 模块可选依赖，
     * 保持原构造签名不变，别处 new 本服务（如测试）不缺参数。
     */
    @org.springframework.beans.factory.annotation.Autowired(required = false)
    private com.lenscabin.ai.repository.AiSalesAgentOrderDraftRepository aiDraftRepo;

    public MerchantWechatPayService(SitePayConfigRepository payConfigRepo,
                                    PaymentRecordRepository payRecordRepo,
                                    SpectacleOrderRepository orderRepo) {
        this.payConfigRepo = payConfigRepo;
        this.payRecordRepo = payRecordRepo;
        this.orderRepo = orderRepo;
    }

    /**
     * 创建微信 Native 支付订单，返回付款码 URL
     * @param siteId 门店/站点ID
     * @param orderId 后台订单ID（SpectacleOrder）
     * @param notifyDomain 回调域名（如 sj.lenscabin.com）
     */
    public PaymentRecord createNativePayment(Long siteId, Long orderId, String notifyDomain) throws Exception {
        return createNativePayment(siteId, orderId, notifyDomain, null);
    }

    /**
     * 创建微信 Native 支付订单（2026-10-22 闭环新增重载：可指定收款金额）。
     *
     * <p><b>为什么要指定金额</b>：AI 开单的订单 {@code totalAmount = 商品原价合计（含加工费）}、
     * {@code actualPayAmount = 导购告知的实收}，两者可以不等（打折时 total &gt; actual）。
     * 本方法原来固定按 {@code totalAmount} 向微信下单 —— 顾客扫码会按<b>原价</b>付款，
     * 实收 918 的单会被扫走 1200。付款金额必须以顾客实付为准，所以这里允许覆盖。</p>
     *
     * @param overrideAmount 实际收款金额（元）；null 时维持旧行为 = order.totalAmount
     */
    public PaymentRecord createNativePayment(Long siteId, Long orderId, String notifyDomain,
                                             java.math.BigDecimal overrideAmount) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("门店未配置微信支付参数 siteId=" + siteId));

        SpectacleOrder order = orderRepo.findById(orderId)
                .orElseThrow(() -> new RuntimeException("订单不存在 id=" + orderId));

        // 收款金额：优先用调用方指定的实收；没有则维持旧行为。
        // ≤0 一律拒绝 —— 微信会拒绝 0 分金额，但更早拦可以给调用方一句人话。
        java.math.BigDecimal payAmount = (overrideAmount != null && overrideAmount.compareTo(java.math.BigDecimal.ZERO) > 0)
                ? overrideAmount : order.getTotalAmount();
        if (payAmount == null || payAmount.compareTo(java.math.BigDecimal.ZERO) <= 0) {
            throw new RuntimeException("收款金额无效（" + payAmount + "），请核对订单金额");
        }

        String outTradeNo = "M" + orderId + "_" + System.currentTimeMillis() % 100000;

        ObjectNode body = mapper.createObjectNode();
        body.put("appid", cfg.getWxAppId());
        body.put("mchid", cfg.getWxMchid());
        body.put("description", "LensCabin配镜订单#" + order.getOrderNo());
        body.put("out_trade_no", outTradeNo);
        body.put("notify_url", "https://" + notifyDomain + "/merchant/api/pay/wechat/notify");
        ObjectNode amount = body.putObject("amount");
        amount.put("total", payAmount.multiply(BigDecimal.valueOf(100)).intValue());
        amount.put("currency", "CNY");

        String bodyStr = mapper.writeValueAsString(body);
        String url = WX_API + "/v3/pay/transactions/native";

        HttpHeaders headers = buildHeaders(cfg, "POST", "/v3/pay/transactions/native", bodyStr);
        ResponseEntity<String> resp = rest.exchange(url, HttpMethod.POST, new HttpEntity<>(bodyStr, headers), String.class);

        if (resp.getStatusCode() == HttpStatus.OK && resp.getBody() != null) {
            ObjectNode result = (ObjectNode) mapper.readTree(resp.getBody());
            String codeUrl = result.get("code_url").asText();
            log.info("微信Native下单成功 orderId={} outTradeNo={}", orderId, outTradeNo);

            PaymentRecord record = new PaymentRecord();
            record.setSiteId(siteId);
            record.setOrderId(orderId);
            record.setOutTradeNo(outTradeNo);
            record.setPlatform("WECHAT");
            record.setAmount(payAmount);
            record.setDescription("LensCabin配镜订单#" + order.getOrderNo());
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
     * 处理微信支付回调，更新订单状态为已支付
     */
    public void handleNotify(HttpServletRequest request, String body, Long siteId) throws Exception {
        SitePayConfig cfg = payConfigRepo.findBySiteId(siteId)
                .orElseThrow(() -> new RuntimeException("门店未配置支付参数"));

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
                record.setPaidAt(LocalDateTime.now());
                record.setNotifyRaw(plainText);
                payRecordRepo.save(record);

                orderRepo.findById(record.getOrderId()).ifPresent(order -> {
                    order.setStatus("PAID");
                    order.setPaymentMethod("WECHAT");
                    order.setPayTime(LocalDateTime.now());
                    order.setActualPayAmount(record.getAmount());
                    orderRepo.save(order);
                    log.info("微信支付回调: 订单{}已支付 transactionId={}", order.getOrderNo(), txnIdFinal);

                    // ---- 回写 AI 开单草稿（2026-10-22 闭环）----
                    // 此前草稿永远停在 CONFIRMED：回调只更订单，findByFormalOrderId 无人调用。
                    // 幂等：已是 PAID（微信可能重发通知）直接跳过；找不到草稿（手动开的单）不影响。
                    // 回写失败只记日志 —— 钱已收，状态回写不该让微信回调报失败（否则微信会重试轰炸）。
                    if (aiDraftRepo != null) {
                        try {
                            aiDraftRepo.findByFormalOrderId(order.getId()).ifPresent(draft -> {
                                if (!"PAID".equals(draft.getDraftStatus())) {
                                    draft.setDraftStatus("PAID");
                                    draft.setPayQrCode(record.getCodeUrl());
                                    draft.setUpdatedAt(LocalDateTime.now());
                                    aiDraftRepo.save(draft);
                                    log.info("微信支付回调: AI草稿#{} 已推至 PAID (formalOrderId={})",
                                            draft.getId(), order.getId());
                                }
                            });
                        } catch (Exception de) {
                            log.warn("微信支付回调: AI草稿状态回写失败（不影响支付结果） orderId={} err={}",
                                    order.getId(), de.getMessage());
                        }
                    }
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

    // ====== 回调验签（微信平台证书公钥）======
    private boolean verifyCallbackSignature(SitePayConfig cfg, String serialNo, String message, String signature) throws Exception {
        PublicKey wxPubKey = getPlatformPublicKey(cfg, serialNo);
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initVerify(wxPubKey);
        sign.update(message.getBytes(StandardCharsets.UTF_8));
        return sign.verify(Base64.getDecoder().decode(signature));
    }

    private PublicKey getPlatformPublicKey(SitePayConfig cfg, String serialNo) throws Exception {
        if (platformCertCache.containsKey(serialNo)) {
            return platformCertCache.get(serialNo);
        }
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
            String decryptedCert = decryptAES256GCM(certPem, cfg.getWxApiV3Key(), certNonce, certAad);
            CertificateFactory cf = CertificateFactory.getInstance("X.509");
            X509Certificate cert = (X509Certificate) cf.generateCertificate(
                    new java.io.ByteArrayInputStream(decryptedCert.getBytes(StandardCharsets.UTF_8)));
            platformCertCache.put(certSerialNo, cert.getPublicKey());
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

    private PrivateKey loadPrivateKey(String pem) throws Exception {
        String content = pem
                .replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] keyBytes = Base64.getDecoder().decode(content);
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        KeyFactory kf = KeyFactory.getInstance("RSA");
        return kf.generatePrivate(spec);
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
}
