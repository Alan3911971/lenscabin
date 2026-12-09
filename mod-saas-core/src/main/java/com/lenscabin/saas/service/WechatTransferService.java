package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.WechatPayConfig;
import com.lenscabin.common.repository.WechatPayConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import javax.crypto.Cipher;
import javax.crypto.spec.GCMParameterSpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.ByteArrayInputStream;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.*;
import java.util.Base64;

/**
 * 微信支付 · 商家转账（APIv3 fund-app/mch-transfer/transfer-bills，新版「商家转账」产品）
 * <p>
 * 用于知遇会员佣金/报酬提现：审核通过后，按收款人小程序 openid 调商家转账，采用
 * 【用户确认收款模式】——发起后状态为 WAIT_USER_CONFIRM，需收款人在微信内确认收款
 * （前端用返回的 package_info 调 JSAPI requestMerchantTransfer 拉起确认页），确认后资金到账。
 * 需商户平台已开通新版「商家转账」产品、配置场景 1005(佣金报酬) 与回调地址/来源IP白名单。
 * </p>
 * <p>
 * 签名/解密逻辑参考 mod-merchant 既有 APIv3 实现，自包含、只读 WechatPayConfig。
 * </p>
 */
@Service
public class WechatTransferService {

    private static final Logger log = LoggerFactory.getLogger(WechatTransferService.class);

    // ★ 新版「商家转账」产品接口（2026-10 起，老版 transfer-to-balance 已不可用于新商户）
    private static final String TRANSFER_URL = "https://api.mch.weixin.qq.com/v3/fund-app/mch-transfer/transfer-bills";
    private static final String QUERY_URL = "https://api.mch.weixin.qq.com/v3/fund-app/mch-transfer/transfer-bills/out-bill-no/";
    private static final String CERT_URL = "https://api.mch.weixin.qq.com/v3/certificates";
    private static final String DEFAULT_APPID = "wx9f54c7127b829f57";
    private static final String DEFAULT_SCENE = "1005"; // 佣金报酬

    /** 转账结果回调地址：需在商户平台「商家转账→回调地址」中备案，且为 HTTPS 可被微信访问（注意带 /public 前缀，绕过本站登录认证） */
    /** ★ 回调必须与承载 FissionTransferNotifyController 的服务域名一致：mod-site-api 对外为 lenscabin.com（前端 apiBase 即 https://lenscabin.com/api/v1），
     *  写 saas.lenscabin.com 会落在另一个 vhost，回调永远打不到，转账状态无法闭环。 */
    private String notifyUrl = "https://lenscabin.com/api/v1/public/fission/withdraw/notify";

    private final WechatPayConfigRepository configRepo;
    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();
    private final Map<String, PublicKey> platformCertCache = new HashMap<>();
    /** 平台证书列表缓存（含序列号/公钥/有效期），用于加密敏感字段(user_name)时选取当前有效证书 */
    private volatile List<PlatformCert> platformCertListCache = null;

    /** 微信平台证书（含序列号与公钥），加密敏感字段时使用 */
    private static class PlatformCert {
        String serial;
        PublicKey publicKey;
        String effectiveTime;
        String expireTime;
        PlatformCert(String serial, PublicKey publicKey, String effectiveTime, String expireTime) {
            this.serial = serial; this.publicKey = publicKey; this.effectiveTime = effectiveTime; this.expireTime = expireTime;
        }
    }

    public WechatTransferService(WechatPayConfigRepository configRepo) {
        this.configRepo = configRepo;
    }

    public void setNotifyUrl(String notifyUrl) {
        if (notifyUrl != null && !notifyUrl.isEmpty()) this.notifyUrl = notifyUrl;
    }

    /** 商户号（前端 JSAPI 拉起确认收款页需要） */
    public String getMchId() {
        WechatPayConfig cfg = getConfig();
        return cfg != null ? cfg.getMchId() : null;
    }

    /** 商户 AppID（前端 JSAPI 拉起确认收款页需要，缺省用默认小程序 appid） */
    public String getAppId() {
        WechatPayConfig cfg = getConfig();
        String appId = cfg != null ? cfg.getAppId() : null;
        return (appId != null && !appId.isEmpty()) ? appId : DEFAULT_APPID;
    }

    private WechatPayConfig getConfig() {
        return configRepo.findByEnabledTrue().stream().findFirst().orElse(null);
    }

    /** 转账结果（同步返回受理状态） */
    public static class TransferResult {
        public String outBillNo;
        public String transferBillNo;
        public String state;       // ACCEPTED / PROCESSING / WAIT_USER_CONFIRM / SUCCESS / FAIL 等
        public String raw;
        public String packageInfo; // 用户确认收款模式：WAIT_USER_CONFIRM 时返回，前端 JSAPI 拉起确认页使用
        public TransferResult(String outBillNo, String transferBillNo, String state, String raw, String packageInfo) {
            this.outBillNo = outBillNo; this.transferBillNo = transferBillNo; this.state = state; this.raw = raw; this.packageInfo = packageInfo;
        }
    }

    /**
     * 发起单笔商家转账（新版「商家转账」transfer-bills，用户确认收款模式）
     * @param openid        收款人小程序 openid
     * @param outBillNo     商户单号（需唯一）
     * @param amountCents   金额（分）
     * @param sceneId       转账场景ID（如 1005）
     * @param remark        转账备注
     * @param userName      收款人真实姓名（可选；转账金额≥2000元时微信【必须】，需平台证书公钥加密）
     */
    public TransferResult transferToBalance(String openid, String outBillNo, int amountCents, String sceneId, String remark, String userName) {
        WechatPayConfig cfg = getConfig();
        if (cfg == null) throw new RuntimeException("未配置微信支付(商家转账)");
        if (cfg.getApiPrivateKey() == null || cfg.getWxSerialNo() == null)
            throw new RuntimeException("微信支付配置缺少 API 私钥或证书序列号(serial_no)，请先更新证书");
        if (cfg.getApiV3Key() == null) throw new RuntimeException("微信支付配置缺少 APIv3 密钥");

        String appid = cfg.getAppId() != null && !cfg.getAppId().isEmpty() ? cfg.getAppId() : DEFAULT_APPID;
        String scene = sceneId != null && !sceneId.isEmpty() ? sceneId : (cfg.getTransferSceneId() != null ? cfg.getTransferSceneId() : DEFAULT_SCENE);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("appid", appid);
        body.put("out_bill_no", outBillNo);
        body.put("transfer_scene_id", scene);
        body.put("openid", openid);
        body.put("transfer_amount", amountCents);   // ★ 新版：顶层整数（分），非老版 amount.total
        body.put("transfer_remark", remark != null && !remark.isEmpty() ? remark : "知遇会员佣金提现");
        body.put("notify_url", notifyUrl);
        body.put("user_recv_perception", "劳务报酬"); // 1005 佣金报酬仅支持：劳务报酬/报销款/企业补贴/开工利是
        // ★ 新版必填：转账场景报备信息（场景 1005 佣金报酬 固定两条，信息类型不可重复）
        List<Map<String, String>> sceneInfos = new ArrayList<>();
        Map<String, String> info1 = new LinkedHashMap<>();
        info1.put("info_type", "岗位类型");
        info1.put("info_content", "知遇会员推广员");
        Map<String, String> info2 = new LinkedHashMap<>();
        info2.put("info_type", "报酬说明");
        info2.put("info_content", "佣金提成");
        sceneInfos.add(info1);
        sceneInfos.add(info2);
        body.put("transfer_scene_report_infos", sceneInfos);

        // 收款人真实姓名：微信 transfer-bills 敏感字段，须用「平台证书公钥」RSA-OAEP 加密后上送。
        // 规则：转账金额 <0.3 元不支持传；0.3 元≤金额<2000 元可选；≥2000 元【必须】传，否则微信 PARAM_ERROR。
        String platformSerial = null;
        if (userName != null && !userName.isEmpty()) {
            if (amountCents < 30) {
                log.warn("转账金额 <0.3 元，微信不支持传 user_name，已忽略姓名: outBillNo={}", outBillNo);
            } else {
                try {
                    PlatformCert pc = getActivePlatformCert(cfg);
                    if (pc == null) throw new RuntimeException("获取微信平台证书失败，无法加密收款人姓名（请检查商户证书/APIv3 密钥）");
                    String enc = rsaEncryptOAEP(userName, pc.publicKey);
                    body.put("user_name", enc);
                    platformSerial = pc.serial;
                } catch (Exception e) {
                    throw new RuntimeException("加密收款人姓名失败: " + e.getMessage(), e);
                }
            }
        }
        if (amountCents >= 200000 && (userName == null || userName.isEmpty())) {
            throw new RuntimeException("提现金额 ≥2000 元，微信要求必填收款人真实姓名（请于申请提现时填写）");
        }

        try {
            String json = mapper.writeValueAsString(body);
            // 打款金额必须可对账：每次请求把实付分数打出来（不含 openid 全量，避免泄露）
            log.info("商家转账请求 outBillNo={} 实付={}分 scene={}", outBillNo, amountCents, scene);
            String auth = buildAuthorization("POST", "/v3/fund-app/mch-transfer/transfer-bills", json, cfg);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            headers.setAccept(Collections.singletonList(MediaType.APPLICATION_JSON));
            headers.set("Authorization", auth);
            headers.set("Accept", "application/json");
            if (platformSerial != null) headers.set("Wechatpay-Serial", platformSerial);
            HttpEntity<String> req = new HttpEntity<>(json, headers);
            ResponseEntity<String> resp = rest.postForEntity(TRANSFER_URL, req, String.class);
            String respBody = resp.getBody();
            log.info("商家转账响应 status={} body={}", resp.getStatusCodeValue(), respBody);
            if (resp.getStatusCode() == HttpStatus.OK) {
                JsonNode node = mapper.readTree(respBody);
                String state = node.has("state") ? node.get("state").asText() : "ACCEPTED";
                String tbNo = node.has("transfer_bill_no") ? node.get("transfer_bill_no").asText() : null;
                // 用户确认收款模式：WAIT_USER_CONFIRM 时返回 package_info，前端拉起确认页用
                String pkg = node.has("package_info") ? node.get("package_info").asText() : null;
                return new TransferResult(outBillNo, tbNo, state, respBody, pkg);
            } else {
                String msg = parseErr(respBody);
                throw new RuntimeException("商家转账失败(" + resp.getStatusCodeValue() + "): " + msg);
            }
        } catch (RuntimeException re) {
            throw re;
        } catch (Exception e) {
            throw new RuntimeException("商家转账异常: " + e.getMessage(), e);
        }
    }

    /** 查询单笔转账状态（用于后台手动同步） */
    public String queryTransferState(String outBillNo) {
        WechatPayConfig cfg = getConfig();
        if (cfg == null) throw new RuntimeException("未配置微信支付");
        try {
            String auth = buildAuthorization("GET", "/v3/fund-app/mch-transfer/transfer-bills/out-bill-no/" + outBillNo, "", cfg);
            HttpHeaders headers = new HttpHeaders();
            headers.set("Authorization", auth);
            headers.set("Accept", "application/json");
            HttpEntity<Void> req = new HttpEntity<>(headers);
            ResponseEntity<String> resp = rest.exchange(QUERY_URL + outBillNo, HttpMethod.GET, req, String.class);
            if (resp.getStatusCode() == HttpStatus.OK) {
                JsonNode node = mapper.readTree(resp.getBody());
                return node.has("state") ? node.get("state").asText() : "UNKNOWN";
            }
            return "QUERY_FAIL:" + resp.getStatusCodeValue();
        } catch (Exception e) {
            return "QUERY_ERR:" + e.getMessage();
        }
    }

    /**
     * 处理微信转账结果回调
     * @return 解析出的 {outBillNo, state} 或 null（验签失败）
     */
    public Map<String, String> handleNotify(String timestamp, String nonce, String body, String signature, String serialNo) {
        try {
            if (!verifyNotifySignature(timestamp, nonce, body, signature, serialNo)) {
                log.error("商家转账回调签名验证失败 serialNo={}", serialNo);
                return null;
            }
            JsonNode root = mapper.readTree(body);
            JsonNode resource = root.get("resource");
            if (resource == null) return null;
            WechatPayConfig cfg = getConfig();
            String cipher = resource.get("ciphertext").asText();
            String nonceStr = resource.get("nonce").asText();
            String ad = resource.has("associated_data") && !resource.get("associated_data").isNull() ? resource.get("associated_data").asText() : "";
            String plain = decryptAES256GCM(cipher, cfg.getApiV3Key(), nonceStr, ad);
            JsonNode data = mapper.readTree(plain);
            Map<String, String> result = new HashMap<>();
            result.put("outBillNo", data.has("out_bill_no") ? data.get("out_bill_no").asText() : "");
            result.put("transferBillNo", data.has("transfer_bill_no") ? data.get("transfer_bill_no").asText() : "");
            result.put("state", data.has("state") ? data.get("state").asText() : "UNKNOWN");
            return result;
        } catch (Exception e) {
            log.error("商家转账回调处理异常", e);
            return null;
        }
    }

    /** 校验回调签名 */
    public boolean verifyNotifySignature(String timestamp, String nonce, String body, String signature, String serialNo) {
        try {
            WechatPayConfig cfg = getConfig();
            PublicKey pub = getPlatformPublicKey(serialNo, cfg);
            if (pub == null) {
                log.error("未找到对应平台证书 serialNo={}", serialNo);
                return false;
            }
            String message = timestamp + "\n" + nonce + "\n" + body + "\n";
            Signature sign = Signature.getInstance("SHA256withRSA");
            sign.initVerify(pub);
            sign.update(message.getBytes(StandardCharsets.UTF_8));
            return sign.verify(Base64.getDecoder().decode(signature));
        } catch (Exception e) {
            log.error("回调签名校验异常", e);
            return false;
        }
    }

    /* ---------------- 签名 / 解密 ---------------- */

    private String buildAuthorization(String method, String urlPath, String body, WechatPayConfig cfg) throws Exception {
        String nonce = genNonce(32);
        long timestamp = Instant.now().getEpochSecond();
        String message = method + "\n" + urlPath + "\n" + timestamp + "\n" + nonce + "\n" + body + "\n";
        String signature = sign(message, cfg.getApiPrivateKey());
        return "WECHATPAY2-SHA256-RSA2048 mchid=\"" + cfg.getMchId()
                + "\",nonce_str=\"" + nonce + "\",signature=\"" + signature
                + "\",timestamp=\"" + timestamp + "\",serial_no=\"" + cfg.getWxSerialNo() + "\"";
    }

    private String sign(String message, String privateKeyPEM) throws Exception {
        Signature sign = Signature.getInstance("SHA256withRSA");
        sign.initSign(parsePrivateKey(privateKeyPEM));
        sign.update(message.getBytes(StandardCharsets.UTF_8));
        return Base64.getEncoder().encodeToString(sign.sign());
    }

    private PrivateKey parsePrivateKey(String pem) throws Exception {
        String clean = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                .replace("-----END RSA PRIVATE KEY-----", "")
                .replaceAll("\\s+", "");
        byte[] keyBytes = Base64.getDecoder().decode(clean);
        PKCS8EncodedKeySpec spec = new PKCS8EncodedKeySpec(keyBytes);
        return KeyFactory.getInstance("RSA").generatePrivate(spec);
    }

    /** 拉取并缓存微信平台证书列表（含序列号/公钥/有效期）。用 APIv3 密钥解密 ciphertext 得到证书 PEM。 */
    private synchronized List<PlatformCert> getAllPlatformCerts(WechatPayConfig cfg) throws Exception {
        if (platformCertListCache != null) return platformCertListCache;
        String auth = buildAuthorization("GET", "/v3/certificates", "", cfg);
        HttpHeaders headers = new HttpHeaders();
        headers.set("Authorization", auth);
        headers.set("Accept", "application/json");
        HttpEntity<Void> req = new HttpEntity<>(headers);
        ResponseEntity<String> resp = rest.exchange(CERT_URL, HttpMethod.GET, req, String.class);
        if (resp.getStatusCode() != HttpStatus.OK) {
            log.error("获取平台证书失败 status={}", resp.getStatusCodeValue());
            return Collections.emptyList();
        }
        List<PlatformCert> list = new ArrayList<>();
        JsonNode root = mapper.readTree(resp.getBody());
        JsonNode data = root.get("data");
        if (data != null) {
            for (JsonNode item : data) {
                String itemSerial = item.has("serial_no") ? item.get("serial_no").asText() : "";
                JsonNode enc = item.get("encrypt_certificate");
                if (enc == null) continue;
                String certPem = decryptAES256GCM(
                        enc.get("ciphertext").asText(),
                        cfg.getApiV3Key(),
                        enc.get("nonce").asText(),
                        enc.has("associated_data") && !enc.get("associated_data").isNull() ? enc.get("associated_data").asText() : "");
                X509Certificate cert = (X509Certificate) CertificateFactory.getInstance("X.509")
                        .generateCertificate(new ByteArrayInputStream(certPem.getBytes(StandardCharsets.UTF_8)));
                String eff = item.has("effective_time") ? item.get("effective_time").asText() : "";
                String exp = item.has("expire_time") ? item.get("expire_time").asText() : "";
                list.add(new PlatformCert(itemSerial, cert.getPublicKey(), eff, exp));
                platformCertCache.put(itemSerial, cert.getPublicKey());
            }
        }
        platformCertListCache = list;
        return list;
    }

    /** 获取微信平台公钥（按 serial 缓存），需先以商户身份拉取 /v3/certificates 并用 APIv3 密钥解密 */
    private PublicKey getPlatformPublicKey(String serialNo, WechatPayConfig cfg) {
        if (platformCertCache.containsKey(serialNo)) return platformCertCache.get(serialNo);
        try {
            getAllPlatformCerts(cfg);
        } catch (Exception e) {
            log.error("拉取平台证书异常", e);
        }
        return platformCertCache.get(serialNo);
    }

    /**
     * 选取当前有效的微信平台证书（用于加密敏感字段 user_name）。
     * 优先选 effective_time<=now<expire_time 且 effective_time 最大者；无则取 effective_time 最大者兜底。
     */
    private PlatformCert getActivePlatformCert(WechatPayConfig cfg) {
        try {
            List<PlatformCert> list = getAllPlatformCerts(cfg);
            if (list.isEmpty()) return null;
            long now = System.currentTimeMillis();
            PlatformCert active = null;
            PlatformCert latest = null;
            for (PlatformCert pc : list) {
                long eff = parseCertTime(pc.effectiveTime);
                long exp = parseCertTime(pc.expireTime);
                if (latest == null || eff > parseCertTime(latest.effectiveTime)) latest = pc;
                if (now >= eff && now < exp) {
                    if (active == null || eff > parseCertTime(active.effectiveTime)) active = pc;
                }
            }
            return active != null ? active : latest;
        } catch (Exception e) {
            log.error("选取平台证书异常", e);
            return null;
        }
    }

    /** 解析微信证书时间（RFC3339，如 2026-08-18T00:00:00+08:00），失败返回 0 */
    private long parseCertTime(String t) {
        if (t == null || t.isEmpty()) return 0;
        try {
            return java.time.OffsetDateTime.parse(t).toInstant().toEpochMilli();
        } catch (Exception e) {
            return 0;
        }
    }

    /** 用微信平台证书公钥 RSA/ECB/OAEPWithSHA-1AndMGF1Padding 加密敏感字段（如收款人姓名），返回 Base64 */
    private String rsaEncryptOAEP(String message, PublicKey pub) throws Exception {
        Cipher cipher = Cipher.getInstance("RSA/ECB/OAEPWithSHA-1AndMGF1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, pub);
        byte[] data = message.getBytes(StandardCharsets.UTF_8);
        byte[] cipherData = cipher.doFinal(data);
        return Base64.getEncoder().encodeToString(cipherData);
    }

    private String decryptAES256GCM(String ciphertext, String apiV3Key, String nonce, String associatedData) throws Exception {
        byte[] key = apiV3Key.getBytes(StandardCharsets.UTF_8);
        byte[] nonceBytes = nonce.getBytes(StandardCharsets.UTF_8);
        byte[] cipherBytes = Base64.getDecoder().decode(ciphertext);
        SecretKeySpec keySpec = new SecretKeySpec(key, "AES");
        GCMParameterSpec gcmSpec = new GCMParameterSpec(128, nonceBytes);
        Cipher cipher = Cipher.getInstance("AES/GCM/NoPadding");
        cipher.init(Cipher.DECRYPT_MODE, keySpec, gcmSpec);
        if (associatedData != null && !associatedData.isEmpty()) {
            cipher.updateAAD(associatedData.getBytes(StandardCharsets.UTF_8));
        }
        byte[] plain = cipher.doFinal(cipherBytes);
        return new String(plain, StandardCharsets.UTF_8);
    }

    private String genNonce(int len) {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        SecureRandom r = new SecureRandom();
        StringBuilder sb = new StringBuilder(len);
        for (int i = 0; i < len; i++) sb.append(chars.charAt(r.nextInt(chars.length())));
        return sb.toString();
    }

    private String parseErr(String respBody) {
        try {
            JsonNode n = mapper.readTree(respBody);
            if (n.has("message")) return n.get("message").asText();
            if (n.has("code")) return n.get("code").asText();
        } catch (Exception ignored) {}
        return respBody;
    }
}
