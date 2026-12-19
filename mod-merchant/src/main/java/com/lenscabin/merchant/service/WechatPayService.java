package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.StoreWechatConfig;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.security.MessageDigest;
import java.security.SecureRandom;
import java.util.*;

@Service("merchantNativePayServiceOld")
public class WechatPayService {

    private final RestTemplate restTemplate = new RestTemplate();
    private static final String UNIFIED_ORDER_URL = "https://api.mch.weixin.qq.com/pay/unifiedorder";

    public String nativePay(String orderNo, String amount, StoreWechatConfig config) throws Exception {
        String appid = config.getMpAppId();
        String mchId = config.getPayMchId();
        String apiKey = config.getPayApiKey();
        String notifyUrl = config.getPayNotifyUrl() != null ? config.getPayNotifyUrl() : "https://sj.lenscabin.com/merchant/wechat/pay/notify";

        if (appid == null || appid.isEmpty()) {
            throw new Exception("请先配置公众号AppID");
        }

        int totalFee = (int) Math.round(Double.parseDouble(amount) * 100);
        String nonceStr = generateNonceStr();

        SortedMap<String, String> params = new TreeMap<>();
        params.put("appid", appid);
        params.put("mch_id", mchId);
        params.put("nonce_str", nonceStr);
        params.put("body", "LensCabin-Order-" + orderNo);
        params.put("out_trade_no", orderNo);
        params.put("total_fee", String.valueOf(totalFee));
        params.put("spbill_create_ip", "127.0.0.1");
        params.put("notify_url", notifyUrl);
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
            throw new Exception("微信支付接口无响应");
        }

        Map<String, String> resp = parseXml(response);
        if (!"SUCCESS".equals(resp.get("return_code"))) {
            throw new Exception("微信支付返回错误: " + resp.get("return_msg"));
        }
        if (!"SUCCESS".equals(resp.get("result_code"))) {
            throw new Exception("下单失败: " + resp.get("err_code_des"));
        }

        String codeUrl = resp.get("code_url");
        if (codeUrl == null || codeUrl.isEmpty()) {
            throw new Exception("未获取到支付二维码链接");
        }
        return codeUrl;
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
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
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
        } catch (Exception e) {
            result.put("return_code", "FAIL");
            result.put("return_msg", "XML解析失败: " + e.getMessage());
        }
        return result;
    }
}