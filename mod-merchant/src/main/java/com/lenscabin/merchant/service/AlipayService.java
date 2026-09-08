package com.lenscabin.merchant.service;

import com.lenscabin.common.entity.StoreWechatConfig;
import org.springframework.stereotype.Service;
import org.springframework.web.client.RestTemplate;

import java.security.KeyFactory;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.text.SimpleDateFormat;
import java.util.*;

@Service
public class AlipayService {

    private final RestTemplate restTemplate = new RestTemplate();
    private static final String GATEWAY_URL = "https://openapi.alipay.com/gateway.do";

    public String precreate(String orderNo, String amount, StoreWechatConfig config) throws Exception {
        String appId = config.getAlipayAppId();
        String privateKey = config.getAlipayPrivateKey();
        String notifyUrl = config.getAlipayNotifyUrl() != null ? config.getAlipayNotifyUrl() : "https://sj.lenscabin.com/merchant/wechat/pay/alipay-notify";

        if (appId == null || appId.isEmpty()) {
            throw new Exception("请先配置支付宝APPID");
        }
        if (privateKey == null || privateKey.isEmpty()) {
            throw new Exception("请先配置支付宝应用私钥");
        }

        String totalAmount = String.format("%.2f", Double.parseDouble(amount));
        String timestamp = new SimpleDateFormat("yyyy-MM-dd HH:mm:ss").format(new Date());

        // 业务参数
        Map<String, String> bizContent = new LinkedHashMap<>();
        bizContent.put("out_trade_no", orderNo);
        bizContent.put("total_amount", totalAmount);
        bizContent.put("subject", "LensCabin订单-" + orderNo);

        // 公共参数
        SortedMap<String, String> params = new TreeMap<>();
        params.put("app_id", appId);
        params.put("method", "alipay.trade.precreate");
        params.put("charset", "utf-8");
        params.put("sign_type", "RSA2");
        params.put("timestamp", timestamp);
        params.put("version", "1.0");
        params.put("notify_url", notifyUrl);
        params.put("biz_content", toJson(bizContent));

        // 签名
        String sign = generateSign(params, privateKey);
        params.put("sign", sign);

        // 发送请求
        StringBuilder formData = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (formData.length() > 0) formData.append("&");
            formData.append(entry.getKey()).append("=").append(java.net.URLEncoder.encode(entry.getValue(), "UTF-8"));
        }

        org.springframework.http.HttpHeaders headers = new org.springframework.http.HttpHeaders();
        headers.setContentType(org.springframework.http.MediaType.APPLICATION_FORM_URLENCODED);
        org.springframework.http.HttpEntity<byte[]> request = new org.springframework.http.HttpEntity<>(formData.toString().getBytes("UTF-8"), headers);
        byte[] respBytes = restTemplate.postForObject(GATEWAY_URL, request, byte[].class);
        String response = respBytes != null ? new String(respBytes, "UTF-8") : null;

        if (response == null) {
            throw new Exception("支付宝接口无响应");
        }

        // 解析响应
        String qrCode = parseQrCode(response);
        if (qrCode == null || qrCode.isEmpty()) {
            throw new Exception("未获取到支付宝二维码: " + response.substring(0, Math.min(200, response.length())));
        }
        return qrCode;
    }

    private String generateSign(SortedMap<String, String> params, String privateKeyStr) throws Exception {
        StringBuilder sb = new StringBuilder();
        for (Map.Entry<String, String> entry : params.entrySet()) {
            if (entry.getValue() != null && !entry.getValue().isEmpty() && !"sign".equals(entry.getKey())) {
                sb.append(entry.getKey()).append("=").append(entry.getValue()).append("&");
            }
        }
        if (sb.length() > 0) sb.deleteCharAt(sb.length() - 1);
        String content = sb.toString();

        // 解析私钥
        String key = privateKeyStr.replace("-----BEGIN PRIVATE KEY-----", "")
                                  .replace("-----END PRIVATE KEY-----", "")
                                  .replace("-----BEGIN RSA PRIVATE KEY-----", "")
                                  .replace("-----END RSA PRIVATE KEY-----", "")
                                  .replaceAll("\s", "");
        byte[] keyBytes = Base64.getDecoder().decode(key);
        PKCS8EncodedKeySpec keySpec = new PKCS8EncodedKeySpec(keyBytes);
        KeyFactory keyFactory = KeyFactory.getInstance("RSA");
        PrivateKey priKey = keyFactory.generatePrivate(keySpec);

        // RSA2 签名
        Signature signature = Signature.getInstance("SHA256WithRSA");
        signature.initSign(priKey);
        signature.update(content.getBytes("UTF-8"));
        return Base64.getEncoder().encodeToString(signature.sign());
    }

    private String toJson(Map<String, String> map) {
        StringBuilder sb = new StringBuilder("{");
        boolean first = true;
        for (Map.Entry<String, String> entry : map.entrySet()) {
            if (!first) sb.append(",");
            sb.append("\"").append(entry.getKey()).append("\":\"").append(entry.getValue()).append("\"");
            first = false;
        }
        sb.append("}");
        return sb.toString();
    }

    private String parseQrCode(String response) {
        // 简单解析 JSON 中的 qr_code 字段
        try {
            int idx = response.indexOf("\"qr_code\"");
            if (idx < 0) return null;
            int colonIdx = response.indexOf(":", idx);
            int quoteStart = response.indexOf("\"", colonIdx + 1);
            int quoteEnd = response.indexOf("\"", quoteStart + 1);
            return response.substring(quoteStart + 1, quoteEnd);
        } catch (Exception e) {
            return null;
        }
    }
}
