package com.lenscabin.saas.service;

import com.lenscabin.common.entity.WechatPayConfig;
import com.lenscabin.common.repository.WechatPayConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;

/**
 * 微信支付服务
 * 实现统一下单接口，生成支付二维码
 * 使用微信支付V2 API（统一下单接口）
 */
@Service
public class WechatPayService {

    private static final Logger logger = LoggerFactory.getLogger(WechatPayService.class);

    private final WechatPayConfigRepository wechatPayConfigRepository;
    private final RestTemplate restTemplate = new RestTemplate();
    private static final String UNIFIED_ORDER_URL = "https://api.mch.weixin.qq.com/pay/unifiedorder";

    public WechatPayService(WechatPayConfigRepository wechatPayConfigRepository) {
        this.wechatPayConfigRepository = wechatPayConfigRepository;
    }

    /**
     * 获取启用的微信支付配置
     */
    public WechatPayConfig getActiveConfig() {
        return wechatPayConfigRepository.findByEnabledTrue().stream().findFirst().orElse(null);
    }

    /**
     * 创建Native支付订单（扫码支付）
     *
     * @param orderNo 订单号
     * @param description 商品描述
     * @param amount 金额（分）
     * @param notifyUrl 回调地址
     * @return 支付二维码链接（code_url）
     */
    public String createNativePayOrder(String orderNo, String description, int amount, String notifyUrl) {
        try {
            WechatPayConfig config = getActiveConfig();
            if (config == null) {
                logger.error("未找到启用的微信支付配置");
                return null;
            }

            logger.info("创建Native支付订单，订单号：{}，金额：{}分，商户号：{}", orderNo, amount, config.getMchId());

            // 使用微信支付V2 API（统一下单接口）
            // ⚠ appid 不能盲目改为读配置：lc_wechat_pay_config.app_id（wx9f54c7127b829f57）
            //   与这里硬编码的 wx05a588674344ed25 不一致，而只有后者在 2026-09-15 实际下单成功过。
            //   V2 统一下单要求 appid 与 mch_id 已绑定，换错会直接报 APPID_MCHID_NOT_MATCH。
            //   切换前必须在微信商户平台确认绑定关系，故此处暂保持已验证值。
            String appid = "wx05a588674344ed25";
            String mchId = config.getMchId();
            String apiKey = config.getApiV2Key();
            String notifyUrlFinal = notifyUrl != null ? notifyUrl : "https://saas.lenscabin.com/api/wechat-pay/callback";

            if (appid == null || appid.isEmpty()) {
                logger.error("公众号AppID为空");
                return null;
            }

            if (mchId == null || mchId.isEmpty()) {
                logger.error("商户号为空");
                return null;
            }

            if (apiKey == null || apiKey.isEmpty()) {
                logger.error("API密钥为空");
                return null;
            }

            String nonceStr = generateNonceStr();

            SortedMap<String, String> params = new TreeMap<>();
            params.put("appid", appid);
            params.put("mch_id", mchId);
            params.put("nonce_str", nonceStr);
            params.put("body", description);
            params.put("out_trade_no", orderNo);
            params.put("total_fee", String.valueOf(amount));
            params.put("spbill_create_ip", "127.0.0.1");
            params.put("notify_url", notifyUrlFinal);
            params.put("trade_type", "NATIVE");
            params.put("product_id", orderNo);

            String sign = generateSign(params, apiKey);
            params.put("sign", sign);

            String xml = toXml(params);
            org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
            headers.setContentType(org.springframework.http.MediaType.APPLICATION_XML);
            org.springframework.http.HttpEntity<byte[]> request = new org.springframework.http.HttpEntity<>(xml.getBytes("UTF-8"), headers);
            byte[] respBytes = restTemplate.postForObject(UNIFIED_ORDER_URL, request, byte[].class);
            String response = respBytes != null ? new String(respBytes, "UTF-8") : null;

            if (response == null) {
                logger.error("微信支付接口无响应");
                return null;
            }

            Map<String, String> resp = parseXml(response);
            if (!"SUCCESS".equals(resp.get("return_code"))) {
                logger.error("微信支付返回错误: {}", resp.get("return_msg"));
                return null;
            }
            if (!"SUCCESS".equals(resp.get("result_code"))) {
                logger.error("下单失败: {}", resp.get("err_code_des"));
                return null;
            }

            String codeUrl = resp.get("code_url");
            if (codeUrl == null || codeUrl.isEmpty()) {
                logger.error("未获取到支付二维码链接");
                return null;
            }

            logger.info("Native支付订单创建成功，订单号：{}，code_url：{}", orderNo, codeUrl);
            return codeUrl;
        } catch (Exception e) {
            logger.error("创建Native支付订单失败，订单号：{}", orderNo, e);
            logger.error("异常类型：{}，异常信息：{}", e.getClass().getName(), e.getMessage());
            if (e.getCause() != null) {
                logger.error("根本原因：{}，根本原因信息：{}", e.getCause().getClass().getName(), e.getCause().getMessage());
            }
            return null;
        }
    }

    private String generateNonceStr() {
        String chars = "abcdefghijklmnopqrstuvwxyzABCDEFGHIJKLMNOPQRSTUVWXYZ0123456789";
        SecureRandom random = new SecureRandom();
        StringBuilder sb = new StringBuilder(32);
        for (int i = 0; i < 32; i++) {
            sb.append(chars.charAt(random.nextInt(chars.length())));
        }
        return sb.toString();
    }

    /**
     * 校验微信支付结果通知（V2）的签名
     *
     * V2 回调签名规则：除 sign 外全部非空字段按字段名字典序拼接 key=value&...，末尾追 &key=apiV2Key，MD5 后转大写。
     * 与统一下单的签名算法完全一致，故直接复用 generateSign。
     *
     * @param params 已解析的回调参数（含 sign）
     * @return true = 签名有效；false = 无效（调用方必须拒绝，不得入账）
     */
    public boolean verifyNotifySign(Map<String, String> params) {
        if (params == null) {
            return false;
        }
        String sign = params.get("sign");
        if (sign == null || sign.trim().isEmpty()) {
            logger.error("[微信回调] 验签失败：缺少 sign 字段");
            return false;
        }
        WechatPayConfig config = getActiveConfig();
        if (config == null || config.getApiV2Key() == null || config.getApiV2Key().trim().isEmpty()) {
            logger.error("[微信回调] 验签失败：未找到启用的支付配置或 apiV2Key 为空");
            return false;
        }
        SortedMap<String, String> sorted = new TreeMap<>(params);
        String expected = generateSign(sorted, config.getApiV2Key().trim());
        boolean ok = expected.equalsIgnoreCase(sign.trim());
        if (!ok) {
            logger.error("[微信回调] 验签不通过：expected={}, actual={}", expected, sign);
        }
        return ok;
    }

    public String generateSign(SortedMap<String, String> params, String apiKey) {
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
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }

    public String toXml(Map<String, String> params) {
        StringBuilder sb = new StringBuilder("<xml>");
        for (Map.Entry<String, String> entry : params.entrySet()) {
            sb.append("<").append(entry.getKey()).append(">")
              .append("<![CDATA[").append(entry.getValue() != null ? entry.getValue() : "").append("]]>")
              .append("</").append(entry.getKey()).append(">");
        }
        sb.append("</xml>");
        return sb.toString();
    }

    public Map<String, String> parseXml(String xml) {
        Map<String, String> result = new HashMap<>();
        try {
            javax.xml.parsers.DocumentBuilderFactory factory = javax.xml.parsers.DocumentBuilderFactory.newInstance();
            // XXE 防护：支付回调是外部可控输入，禁止 DOCTYPE 与外部实体
            factory.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
            factory.setFeature("http://xml.org/sax/features/external-general-entities", false);
            factory.setFeature("http://xml.org/sax/features/external-parameter-entities", false);
            factory.setExpandEntityReferences(false);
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
            result.put("return_code", "FAIL");
            result.put("return_msg", "XML解析失败: " + e.getMessage());
        }
        return result;
    }
}
