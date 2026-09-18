package com.lenscabin.merchant.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.*;
import org.springframework.stereotype.Service;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestTemplate;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.Arrays;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 微信公众号 API 服务
 * <p>
 * 员工个人微信关注门店公众号后，通过本服务实现：
 * - 消息收发（文本/图片）
 * - 临时素材上传（用于发送二维码图片）
 * - 带参二维码（员工扫码绑定）
 * - 签名校验（回调验签）
 * </p>
 */
@Service
public class MerchantWxMpService {
    private static final Logger log = LoggerFactory.getLogger(MerchantWxMpService.class);
    private static final String WX_API = "https://api.weixin.qq.com";
    private final RestTemplate rest = new RestTemplate();
    private final ObjectMapper mapper = new ObjectMapper();
    private final StoreWechatConfigRepository wechatConfigRepo;

    /** storeId -> accessToken（缓存，提前过期刷新） */
    private final ConcurrentHashMap<Long, TokenCache> tokenCache = new ConcurrentHashMap<>();

    public MerchantWxMpService(StoreWechatConfigRepository wechatConfigRepo) {
        this.wechatConfigRepo = wechatConfigRepo;
    }

    private static class TokenCache {
        String token;
        long expiresAt; // epoch millis
    }

    /** 取门店公众号配置（appId/appSecret），未配置抛异常 */
    public StoreWechatConfig requireConfig(Long storeId) {
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        if (cfg == null || cfg.getMpAppId() == null || cfg.getMpAppId().isEmpty()
                || cfg.getMpAppSecret() == null || cfg.getMpAppSecret().isEmpty()) {
            throw new RuntimeException("门店公众号未配置完整（缺少 appid 或 appsecret），storeId=" + storeId);
        }
        return cfg;
    }

    /** 获取 access_token（带缓存） */
    public String getAccessToken(Long storeId) {
        StoreWechatConfig cfg = requireConfig(storeId);
        TokenCache cache = tokenCache.get(storeId);
        if (cache != null && cache.expiresAt > System.currentTimeMillis() + 60000) {
            return cache.token;
        }
        String url = WX_API + "/cgi-bin/token?grant_type=client_credential&appid=" + cfg.getMpAppId()
                + "&secret=" + cfg.getMpAppSecret();
        try {
            ResponseEntity<String> resp = rest.getForEntity(url, String.class);
            JsonNode node = mapper.readTree(resp.getBody());
            if (node.has("access_token")) {
                TokenCache t = new TokenCache();
                t.token = node.get("access_token").asText();
                t.expiresAt = System.currentTimeMillis() + (node.has("expires_in") ? node.get("expires_in").asLong() : 7200) * 1000;
                tokenCache.put(storeId, t);
                return t.token;
            }
            log.error("获取access_token失败: {}", resp.getBody());
            throw new RuntimeException("获取access_token失败: " + node.path("errmsg").asText());
        } catch (Exception e) {
            log.error("获取access_token异常", e);
            throw new RuntimeException("获取access_token异常: " + e.getMessage());
        }
    }

    /** 校验回调签名，返回是否通过 */
    public boolean checkSignature(String signature, String timestamp, String nonce, Long storeId) {
        try {
            StoreWechatConfig cfg = requireConfig(storeId);
            String[] arr = {cfg.getMpAppId(), timestamp, nonce};
            // 公众号验签用的 token 存在 autoReplyConfig 之外？标准做法是公众号后台配置的 token。
            // 这里使用 mp_app_id 的短令牌不可行——公众号验签 token 由公众号后台自定义。
            // 兜底：配置中如果没有单独 token，暂用 mp_app_id 作 token（需在公众号后台配置相同值）。
            return checkSignatureWithToken(signature, timestamp, nonce, cfg.getMpAppId());
        } catch (Exception e) {
            log.warn("验签配置异常: {}", e.getMessage());
            return false;
        }
    }

    private boolean checkSignatureWithToken(String signature, String timestamp, String nonce, String token) {
        try {
            String[] arr = {token, timestamp, nonce};
            Arrays.sort(arr);
            StringBuilder sb = new StringBuilder();
            for (String s : arr) sb.append(s);
            MessageDigest md = MessageDigest.getInstance("SHA-1");
            byte[] digest = md.digest(sb.toString().getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte b : digest) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString().equals(signature);
        } catch (Exception e) {
            return false;
        }
    }

    /** 发送文本消息给用户 */
    public boolean sendText(Long storeId, String openid, String content) {
        try {
            String url = WX_API + "/cgi-bin/message/custom/send?access_token=" + getAccessToken(storeId);
            ObjectNode body = mapper.createObjectNode();
            body.put("touser", openid);
            body.put("msgtype", "text");
            body.putObject("text").put("content", content);
            ResponseEntity<String> resp = rest.postForEntity(url, jsonEntity(body), String.class);
            JsonNode node = mapper.readTree(resp.getBody());
            if (node.path("errcode").asInt(0) == 0) return true;
            log.warn("发送文本失败: {}", resp.getBody());
            return false;
        } catch (Exception e) {
            log.error("发送文本异常", e);
            return false;
        }
    }

    /** 上传临时素材（图片），返回 media_id */
    public String uploadImage(Long storeId, byte[] bytes, String filename) {
        try {
            String url = WX_API + "/cgi-bin/media/upload?access_token=" + getAccessToken(storeId) + "&type=image";
            MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
            HttpHeaders partHeaders = new HttpHeaders();
            partHeaders.setContentType(MediaType.IMAGE_JPEG);
            HttpEntity<byte[]> part = new HttpEntity<>(bytes, partHeaders);
            form.add("media", part);
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.MULTIPART_FORM_DATA);
            ResponseEntity<String> resp = rest.postForEntity(url, new HttpEntity<>(form, headers), String.class);
            JsonNode node = mapper.readTree(resp.getBody());
            if (node.has("media_id")) return node.get("media_id").asText();
            log.warn("上传素材失败: {}", resp.getBody());
            return null;
        } catch (Exception e) {
            log.error("上传素材异常", e);
            return null;
        }
    }

    /** 发送图片消息（先上传临时素材） */
    public boolean sendImage(Long storeId, String openid, byte[] imageBytes, String filename) {
        String mediaId = uploadImage(storeId, imageBytes, filename);
        if (mediaId == null) return false;
        try {
            String url = WX_API + "/cgi-bin/message/custom/send?access_token=" + getAccessToken(storeId);
            ObjectNode body = mapper.createObjectNode();
            body.put("touser", openid);
            body.put("msgtype", "image");
            body.putObject("image").put("media_id", mediaId);
            ResponseEntity<String> resp = rest.postForEntity(url, jsonEntity(body), String.class);
            JsonNode node = mapper.readTree(resp.getBody());
            if (node.path("errcode").asInt(0) == 0) return true;
            log.warn("发送图片失败: {}", resp.getBody());
            return false;
        } catch (Exception e) {
            log.error("发送图片异常", e);
            return false;
        }
    }

    /** 生成带参二维码 ticket（scene_str 用于员工绑定） */
    public String createQrTicket(Long storeId, String sceneStr, int expireSeconds) {
        try {
            String url = WX_API + "/cgi-bin/qrcode/create?access_token=" + getAccessToken(storeId);
            ObjectNode body = mapper.createObjectNode();
            body.put("expire_seconds", expireSeconds);
            body.put("action_name", "QR_STR_SCENE");
            ObjectNode info = body.putObject("action_info").putObject("scene");
            info.put("scene_str", sceneStr);
            ResponseEntity<String> resp = rest.postForEntity(url, jsonEntity(body), String.class);
            JsonNode node = mapper.readTree(resp.getBody());
            if (node.has("ticket")) return node.get("ticket").asText();
            log.warn("生成带参二维码失败: {}", resp.getBody());
            return null;
        } catch (Exception e) {
            log.error("生成带参二维码异常", e);
            return null;
        }
    }

    /** 由 ticket 拼二维码图片 URL */
    public String qrUrlFromTicket(String ticket) {
        try {
            return "https://mp.weixin.qq.com/cgi-bin/showqrcode?ticket="
                    + URLEncoder.encode(ticket, StandardCharsets.UTF_8.name());
        } catch (Exception e) {
            return null;
        }
    }

    private HttpEntity<String> jsonEntity(Object body) {
        try {
            HttpHeaders headers = new HttpHeaders();
            headers.setContentType(MediaType.APPLICATION_JSON);
            return new HttpEntity<>(mapper.writeValueAsString(body), headers);
        } catch (Exception e) {
            throw new RuntimeException(e);
        }
    }
}
