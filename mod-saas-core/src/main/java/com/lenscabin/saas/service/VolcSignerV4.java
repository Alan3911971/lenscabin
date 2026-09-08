package com.lenscabin.saas.service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * 火山引擎 API 签名 v4
 * 参考: volcenginesdkcore/signv4.py (官方 Python SDK 实现)
 */
public class VolcSignerV4 {

    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss'Z'");

    private final String accessKey;
    private final String secretKey;
    private final String region;
    private final String service;

    public VolcSignerV4(String accessKey, String secretKey, String region, String service) {
        this.accessKey = accessKey;
        this.secretKey = secretKey;
        this.region = region != null ? region : "cn-north-1";
        this.service = service != null ? service : "cv";
    }

    public String sign(String method, String uri, String query,
                        String body, Map<String, String> extraHeaders) {
        return signWithTime(method, uri, query, body, extraHeaders, ZonedDateTime.now(ZoneOffset.UTC));
    }

    public String signWithTime(String method, String uri, String query,
                        String body, Map<String, String> extraHeaders, ZonedDateTime now) {
        try {
            String formatDate = now.format(TIME_FMT);
            String dateStr = formatDate.substring(0, 8);

            if (uri == null || uri.isEmpty()) uri = "/";

            // 1. 构建请求头（SDK 只签名 Content-Type, Content-Md5, Host, X-* 开头的头）
            TreeMap<String, String> headers = new TreeMap<>();
            headers.put("content-type", "application/json");
            headers.put("host", "visual.volcengineapi.com");
            headers.put("x-content-sha256", sha256Hex(body));
            headers.put("x-date", formatDate);

            // 合并额外头（只保留需要签名的）
            if (extraHeaders != null) {
                for (var entry : extraHeaders.entrySet()) {
                    String key = entry.getKey().toLowerCase();
                    if (key.equals("content-type") || key.equals("content-md5")
                        || key.equals("host") || key.startsWith("x-")) {
                        headers.put(key, entry.getValue());
                    }
                }
            }

            // Host 头去掉标准端口
            String hostVal = headers.get("host");
            if (hostVal != null && hostVal.contains(":")) {
                String[] parts = hostVal.split(":");
                if (parts.length == 2 && (parts[1].equals("80") || parts[1].equals("443"))) {
                    headers.put("host", parts[0]);
                }
            }

            // 2. 构建签名头字符串
            StringBuilder signedHeadersStr = new StringBuilder();
            StringBuilder signedHeaderKeys = new StringBuilder();
            boolean first = true;
            for (var entry : headers.entrySet()) {
                signedHeadersStr.append(entry.getKey()).append(":").append(entry.getValue().trim()).append("\n");
                if (!first) signedHeaderKeys.append(";");
                signedHeaderKeys.append(entry.getKey());
                first = false;
            }

            // 3. 规范请求
            String canonicalRequest = method + "\n" +
                uri + "\n" +
                canonicalQuery(query) + "\n" +
                signedHeadersStr + "\n" +
                signedHeaderKeys + "\n" +
                sha256Hex(body);

            // 4. 待签字符串
            String credentialScope = dateStr + "/" + region + "/" + service + "/request";
            String stringToSign = "HMAC-SHA256\n" +
                formatDate + "\n" +
                credentialScope + "\n" +
                sha256Hex(canonicalRequest);

            // 5. 计算签名（关键：直接用 sk，不用 "VOLC" 前缀）
            byte[] signingKey = getSignatureKey(secretKey, dateStr, region, service);
            byte[] signature = hmacSha256(signingKey, stringToSign);
            String signatureHex = bytesToHex(signature);

            // 6. 构造 Authorization
            return "HMAC-SHA256" + " Credential=" + accessKey + "/" + credentialScope +
                ", SignedHeaders=" + signedHeaderKeys +
                ", Signature=" + signatureHex;

        } catch (Exception e) {
            throw new RuntimeException("Volc sign error", e);
        }
    }

    public String generateXDate() {
        return ZonedDateTime.now(ZoneOffset.UTC).format(TIME_FMT);
    }

    /**
     * 规范化查询字符串（按 key 排序，URL 编码）
     */
    private String canonicalQuery(String query) {
        if (query == null || query.isEmpty()) return "";
        String[] pairs = query.split("&");
        TreeMap<String, String> params = new TreeMap<>();
        for (String pair : pairs) {
            int eq = pair.indexOf('=');
            if (eq > 0) {
                String key = urlEncode(pair.substring(0, eq));
                String val = urlEncode(pair.substring(eq + 1));
                params.put(key, val);
            }
        }
        StringBuilder sb = new StringBuilder();
        boolean first = true;
        for (var entry : params.entrySet()) {
            if (!first) sb.append("&");
            sb.append(entry.getKey()).append("=").append(entry.getValue());
            first = false;
        }
        return sb.toString();
    }

    private String urlEncode(String s) {
        try {
            return URLEncoder.encode(s, "UTF-8")
                .replace("+", "%20")
                .replace("*", "%2A")
                .replace("%7E", "~");
        } catch (Exception e) {
            return s;
        }
    }

    /**
     * 签名密钥派生（关键：直接用 sk，不用 "VOLC" 前缀）
     */
    private byte[] getSignatureKey(String secret, String date, String region, String service) throws Exception {
        byte[] kDate = hmacSha256(secret.getBytes(StandardCharsets.UTF_8), date);
        byte[] kRegion = hmacSha256(kDate, region);
        byte[] kService = hmacSha256(kRegion, service);
        return hmacSha256(kService, "request");
    }

    private byte[] hmacSha256(byte[] key, String data) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(key, "HmacSHA256"));
        return mac.doFinal(data.getBytes(StandardCharsets.UTF_8));
    }

    private String sha256Hex(String data) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] hash = md.digest(data.getBytes(StandardCharsets.UTF_8));
        return bytesToHex(hash);
    }

    private String bytesToHex(byte[] bytes) {
        StringBuilder sb = new StringBuilder(bytes.length * 2);
        for (byte b : bytes) {
            sb.append(String.format("%02x", b & 0xff));
        }
        return sb.toString();
    }
}
