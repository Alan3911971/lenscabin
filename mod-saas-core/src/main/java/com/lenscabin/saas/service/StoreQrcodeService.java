package com.lenscabin.saas.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import org.springframework.stereotype.Service;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.Optional;

/**
 * 工厂店小程序码生成。
 *
 * 用门店微信配置（lc_store_wechat_config，store_id=1）里的 mini_app_id / mini_app_secret
 * 调微信 getwxacodeunlimit，scene 里带门店编号（如 c866），页面为小程序首页。
 * 生成失败不影响开店，调用方自行记录原因。
 */
@Service
public class StoreQrcodeService {

    private static final ObjectMapper MAPPER = new ObjectMapper();
    /** 生成码指向的小程序页面（门店首页） */
    private static final String PAGE = "pages/index/index";

    private final StoreWechatConfigRepository wechatRepo;

    public StoreQrcodeService(StoreWechatConfigRepository wechatRepo) {
        this.wechatRepo = wechatRepo;
    }

    /**
     * @param storeCode 门店编号，如 866
     * @return 可公网访问的图片 URL；失败抛异常
     */
    public String generateByStoreCode(String storeCode) throws Exception {
        String appId = null, appSecret = null;
        Optional<StoreWechatConfig> cfg = wechatRepo.findByStoreId(1L);
        if (cfg.isPresent()) {
            appId = cfg.get().getMiniAppId();
            appSecret = cfg.get().getMiniAppSecret();
        }
        if (appId == null || appId.isBlank() || appSecret == null || appSecret.isBlank()) {
            throw new IllegalStateException("门店未配置小程序 AppID/AppSecret");
        }

        String accessToken = fetchAccessToken(appId, appSecret);

        String body = "{\"scene\":\"" + ("c" + storeCode) + "\","
                + "\"page\":\"" + PAGE + "\","
                + "\"check_path\":false,"
                + "\"width\":430}";

        HttpURLConnection conn = (HttpURLConnection) new URL(
                "https://api.weixin.qq.com/wxa/getwxacodeunlimit?access_token=" + accessToken).openConnection();
        conn.setRequestMethod("POST");
        conn.setDoOutput(true);
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(15000);
        conn.setRequestProperty("Content-Type", "application/json; charset=UTF-8");
        try (OutputStream os = conn.getOutputStream()) {
            os.write(body.getBytes("UTF-8"));
        }

        String contentType = conn.getContentType();
        byte[] bytes;
        try (InputStream in = conn.getInputStream()) {
            ByteArrayOutputStream bos = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                bos.write(buf, 0, n);
            }
            bytes = bos.toByteArray();
        }

        if (contentType != null && contentType.toLowerCase().contains("json")) {
            JsonNode node = MAPPER.readTree(bytes);
            throw new IllegalStateException("微信返回错误："
                    + node.path("errcode").asText() + " " + node.path("errmsg").asText());
        }

        // nginx 将 /uploads/ 映射到 /www/wwwroot/lenscabin.com/uploads/，必须写到同一目录才能公网访问
        String uploadDir = System.getProperty("lenscabin.upload.dir", "/www/wwwroot/lenscabin.com/uploads");
        Path dir = Paths.get(uploadDir, "storecode");
        Files.createDirectories(dir);
        Path file = dir.resolve("store-" + storeCode + ".png");
        Files.write(file, bytes);

        return "https://lenscabin.com/uploads/storecode/store-" + storeCode + ".png";
    }

    private String fetchAccessToken(String appId, String appSecret) throws Exception {
        String url = "https://api.weixin.qq.com/cgi-bin/token?grant_type=client_credential&appid="
                + appId + "&secret=" + appSecret;
        HttpURLConnection conn = (HttpURLConnection) new URL(url).openConnection();
        conn.setConnectTimeout(8000);
        conn.setReadTimeout(8000);
        try (InputStream in = conn.getInputStream()) {
            JsonNode node = MAPPER.readTree(in);
            String token = node.path("access_token").asText(null);
            if (token == null || token.isEmpty()) {
                throw new IllegalStateException("获取 access_token 失败：" + node.path("errmsg").asText());
            }
            return token;
        }
    }
}
