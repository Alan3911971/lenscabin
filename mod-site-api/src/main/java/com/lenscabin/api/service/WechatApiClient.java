package com.lenscabin.api.service;

import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * 微信 API 底层客户端
 *
 * 处理 access_token 获取/缓存/自动刷新，统一构建 WeChat API 请求。
 * 每个门店拥有自己的公众号/小程序配置，token 按 storeId 隔离。
 */
@Component
public class WechatApiClient {

    private static final Logger log = LoggerFactory.getLogger(WechatApiClient.class);

    private static final String MP_TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/token";
    private static final String MINI_TOKEN_URL = "https://api.weixin.qq.com/cgi-bin/token";
    private static final String WECHAT_API_BASE = "https://api.weixin.qq.com";

    // Token 提前 5 分钟刷新，避免边界失效
    private static final long TOKEN_REFRESH_MARGIN_SEC = 300;

    private final HttpClient httpClient;
    private final StoreWechatConfigRepository wechatConfigRepo;

    // 内存 token 缓存: storeId -> (token, expiresAt)
    private final java.util.concurrent.ConcurrentHashMap<Long, TokenEntry> mpTokenCache = new java.util.concurrent.ConcurrentHashMap<>();
    private final java.util.concurrent.ConcurrentHashMap<Long, TokenEntry> miniTokenCache = new java.util.concurrent.ConcurrentHashMap<>();

    public WechatApiClient(StoreWechatConfigRepository wechatConfigRepo) {
        this.wechatConfigRepo = wechatConfigRepo;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * 获取门店公众号 access_token（自动缓存+刷新）
     */
    public String getMpAccessToken(Long storeId) {
        TokenEntry cached = mpTokenCache.get(storeId);
        if (cached != null && !cached.isExpired()) {
            return cached.token;
        }
        return refreshMpToken(storeId);
    }

    /**
     * 获取门店小程序 access_token（自动缓存+刷新）
     */
    public String getMiniAccessToken(Long storeId) {
        TokenEntry cached = miniTokenCache.get(storeId);
        if (cached != null && !cached.isExpired()) {
            return cached.token;
        }
        return refreshMiniToken(storeId);
    }

    /**
     * 发送 GET 请求到微信 API（自动带 access_token）
     */
    public String getWithToken(Long storeId, String path, String queryParams) {
        String token = getMpAccessToken(storeId);
        return httpGet(WECHAT_API_BASE + path + "?access_token=" + urlEncode(token)
                + (queryParams != null && !queryParams.isEmpty() ? "&" + queryParams : ""));
    }

    /**
     * 发送 POST 请求到微信 API（自动带 access_token）
     */
    public String postWithToken(Long storeId, String path, String jsonBody) {
        String token = getMpAccessToken(storeId);
        return httpPost(WECHAT_API_BASE + path + "?access_token=" + urlEncode(token), jsonBody);
    }

    /**
     * 使用小程序 access_token 发送 POST
     */
    public String postWithMiniToken(Long storeId, String path, String jsonBody) {
        String token = getMiniAccessToken(storeId);
        return httpPost(WECHAT_API_BASE + path + "?access_token=" + urlEncode(token), jsonBody);
    }

    /**
     * 使用小程序 access_token 发送 POST，返回原始字节流（如 getwxacodeunlimit 小程序码图片）
     */
    public byte[] postWithMiniTokenBytes(Long storeId, String path, String jsonBody) {
        String token = getMiniAccessToken(storeId);
        if (token == null) return null;
        return httpPostBytes(WECHAT_API_BASE + path + "?access_token=" + urlEncode(token), jsonBody);
    }

    /**
     * 小程序登录 code 换取 openid（jscode2session）
     * 使用 lc_store_wechat_config 中的小程序 appId/secret；失败返回 null
     */
    public String code2Openid(Long storeId, String code) {
        if (storeId == null || isEmpty(code)) return null;
        StoreWechatConfig cfg = findConfig(storeId);
        if (cfg == null || isEmpty(cfg.getMiniAppId()) || isEmpty(cfg.getMiniAppSecret())) {
            log.warn("[WechatApiClient] 门店 {} 小程序未配置 appId/secret，无法换取 openid", storeId);
            return null;
        }
        String url = "https://api.weixin.qq.com/sns/jscode2session?appid=" + urlEncode(cfg.getMiniAppId())
                + "&secret=" + urlEncode(cfg.getMiniAppSecret())
                + "&js_code=" + urlEncode(code)
                + "&grant_type=authorization_code";
        String resp = httpGet(url);
        if (resp == null || resp.contains("errcode")) {
            log.error("[WechatApiClient] code2Openid 失败 storeId={}: {}", storeId, resp);
            return null;
        }
        try {
            var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp);
            String openid = json.path("openid").asText("");
            return openid.isEmpty() ? null : openid;
        } catch (Exception e) {
            log.error("[WechatApiClient] 解析 jscode2session 失败 storeId={}: {}", storeId, e.getMessage());
            return null;
        }
    }

    // ====== Token 刷新 ======

    private synchronized String refreshMpToken(Long storeId) {
        // 双重检查
        TokenEntry cached = mpTokenCache.get(storeId);
        if (cached != null && !cached.isExpired()) {
            return cached.token;
        }
        StoreWechatConfig cfg = findConfig(storeId);
        if (cfg == null || isEmpty(cfg.getMpAppId()) || isEmpty(cfg.getMpAppSecret())) {
            log.warn("[WechatApiClient] 门店 {} 公众号未配置 appId/secret", storeId);
            return null;
        }
        String resp = httpGet(MP_TOKEN_URL + "?grant_type=client_credential"
                + "&appid=" + urlEncode(cfg.getMpAppId())
                + "&secret=" + urlEncode(cfg.getMpAppSecret()));
        return parseAndCacheToken(storeId, resp, mpTokenCache);
    }

    private synchronized String refreshMiniToken(Long storeId) {
        TokenEntry cached = miniTokenCache.get(storeId);
        if (cached != null && !cached.isExpired()) {
            return cached.token;
        }
        StoreWechatConfig cfg = findConfig(storeId);
        if (cfg == null || isEmpty(cfg.getMiniAppId()) || isEmpty(cfg.getMiniAppSecret())) {
            log.warn("[WechatApiClient] 门店 {} 小程序未配置 appId/secret", storeId);
            return null;
        }
        String resp = httpGet(MINI_TOKEN_URL + "?grant_type=client_credential"
                + "&appid=" + urlEncode(cfg.getMiniAppId())
                + "&secret=" + urlEncode(cfg.getMiniAppSecret()));
        return parseAndCacheToken(storeId, resp, miniTokenCache);
    }

    private String parseAndCacheToken(Long storeId, String resp,
                                       java.util.concurrent.ConcurrentHashMap<Long, TokenEntry> cache) {
        if (resp == null || resp.contains("errcode")) {
            log.error("[WechatApiClient] 获取 token 失败 storeId={}: {}", storeId, resp);
            return null;
        }
        try {
            var json = new com.fasterxml.jackson.databind.ObjectMapper().readTree(resp);
            String token = json.get("access_token").asText();
            int expiresIn = json.get("expires_in").asInt(7200);
            cache.put(storeId, new TokenEntry(token, Instant.now().plusSeconds(expiresIn - TOKEN_REFRESH_MARGIN_SEC)));
            log.info("[WechatApiClient] Token 刷新成功 storeId={}, expires_in={}s", storeId, expiresIn);
            return token;
        } catch (Exception e) {
            log.error("[WechatApiClient] 解析 token 响应失败 storeId={}: {}", storeId, e.getMessage());
            return null;
        }
    }

    // ====== 低层 HTTP ======

    private byte[] httpPostBytes(String url, String jsonBody) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json;charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
            return resp.body();
        } catch (Exception e) {
            log.error("[WechatApiClient] POST(byte) 失败 {}: {}", url, e.getMessage());
            return null;
        }
    }

    private String httpGet(String url) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .GET()
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.body();
        } catch (Exception e) {
            log.error("[WechatApiClient] GET 失败 {}: {}", url, e.getMessage());
            return null;
        }
    }

    private String httpPost(String url, String jsonBody) {
        try {
            HttpRequest req = HttpRequest.newBuilder()
                    .uri(URI.create(url))
                    .timeout(Duration.ofSeconds(15))
                    .header("Content-Type", "application/json;charset=utf-8")
                    .POST(HttpRequest.BodyPublishers.ofString(jsonBody, StandardCharsets.UTF_8))
                    .build();
            HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
            return resp.body();
        } catch (Exception e) {
            log.error("[WechatApiClient] POST 失败 {}: {}", url, e.getMessage());
            return null;
        }
    }

    // ====== 工具方法 ======

    private StoreWechatConfig findConfig(Long storeId) {
        Optional<StoreWechatConfig> opt = wechatConfigRepo.findByStoreId(storeId);
        return opt.orElse(null);
    }

    private static boolean isEmpty(String s) {
        return s == null || s.isBlank();
    }

    private static String urlEncode(String s) {
        return URLEncoder.encode(s, StandardCharsets.UTF_8);
    }

    // ====== 内部类 ======

    private static class TokenEntry {
        final String token;
        final Instant expiresAt;

        TokenEntry(String token, Instant expiresAt) {
            this.token = token;
            this.expiresAt = expiresAt;
        }

        boolean isExpired() {
            return Instant.now().isAfter(expiresAt);
        }
    }
}
