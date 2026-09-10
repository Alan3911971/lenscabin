package com.lenscabin.api.controller;

import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.repository.StoreConfigRepository;
import org.springframework.web.bind.annotation.*;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;

@RestController
@RequestMapping("/api/v1/auth/qrcode")
public class QrCodeAuthController {

    private final StoreConfigRepository storeConfigRepo;

    public QrCodeAuthController(StoreConfigRepository storeConfigRepo) {
        this.storeConfigRepo = storeConfigRepo;
    }

    // 内存存储登录token状态（后续可改数据库）
    private static final Map<String, Map<String, Object>> tokenStore = new ConcurrentHashMap<>();
    private static final long TOKEN_EXPIRE_MS = 5 * 60 * 1000; // 5分钟过期
    private static final String DEFAULT_QRCODE_URL = "/images/miniapp-qrcode.png";

    /**
     * 获取小程序配置（公开API，供前端登录引导页使用）
     */
    @GetMapping("/config")
    public Map<String, Object> getConfig(@RequestParam(required = false) Long storeId) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            String qrcodeUrl = DEFAULT_QRCODE_URL;
            String appId = "";
            String appName = "LensCabin试镜舱";

            // 从店铺配置表读取
            if (storeId != null) {
                Optional<StoreConfig> qrcodeCfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, "miniapp_qrcode_url");
                if (qrcodeCfg.isPresent() && qrcodeCfg.get().getConfigValue() != null && !qrcodeCfg.get().getConfigValue().isBlank()) {
                    qrcodeUrl = qrcodeCfg.get().getConfigValue();
                }
                Optional<StoreConfig> appIdCfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, "miniapp_app_id");
                if (appIdCfg.isPresent() && appIdCfg.get().getConfigValue() != null) {
                    appId = appIdCfg.get().getConfigValue();
                }
            }

            r.put("success", true);
            r.put("qrcodeUrl", qrcodeUrl);
            r.put("appId", appId);
            r.put("appName", appName);
            r.put("message", "获取配置成功");
        } catch (Exception e) {
            r.put("success", false);
            r.put("qrcodeUrl", DEFAULT_QRCODE_URL);
            r.put("message", "获取配置失败: " + e.getMessage());
        }
        return r;
    }

    /**
     * 生成登录token
     */
    @PostMapping("/generate")
    public Map<String, Object> generate(@RequestBody(required = false) Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Long storeId = body != null && body.get("storeId") != null ? Long.valueOf(body.get("storeId").toString()) : null;

            String token = UUID.randomUUID().toString().replace("-", "");
            Map<String, Object> data = new HashMap<>();
            data.put("token", token);
            data.put("status", "WAITING"); // WAITING / SCANNED / CONFIRMED / EXPIRED
            data.put("createTime", System.currentTimeMillis());
            data.put("storeId", storeId);
            tokenStore.put(token, data);

            // 从店铺配置读取二维码URL
            String qrcodeUrl = DEFAULT_QRCODE_URL;
            if (storeId != null) {
                Optional<StoreConfig> qrcodeCfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, "miniapp_qrcode_url");
                if (qrcodeCfg.isPresent() && qrcodeCfg.get().getConfigValue() != null && !qrcodeCfg.get().getConfigValue().isBlank()) {
                    qrcodeUrl = qrcodeCfg.get().getConfigValue();
                }
            }

            // 清理过期token
            cleanExpiredTokens();

            r.put("success", true);
            r.put("token", token);
            r.put("qrcodeUrl", qrcodeUrl);
            r.put("expireSeconds", 300);
            r.put("message", "登录token生成成功");
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "生成失败: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        return r;
    }

    /**
     * 小程序扫码授权登录
     */
    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            String token = (String) body.get("token");
            if (token == null || token.isEmpty()) {
                r.put("success", false);
                r.put("message", "token不能为空");
                return r;
            }

            Map<String, Object> data = tokenStore.get(token);
            if (data == null) {
                r.put("success", false);
                r.put("message", "token不存在或已过期");
                return r;
            }

            // 检查是否过期
            long createTime = (Long) data.get("createTime");
            if (System.currentTimeMillis() - createTime > TOKEN_EXPIRE_MS) {
                data.put("status", "EXPIRED");
                r.put("success", false);
                r.put("message", "token已过期");
                return r;
            }

            // 获取storeId
            Long storeId = data.get("storeId") != null ? (Long) data.get("storeId") : null;

            // 通过code换取openid（如果传入了code）
            String openid = body.get("openid") != null ? body.get("openid").toString() : "";
            String code = body.get("code") != null ? body.get("code").toString() : "";
            if (!code.isEmpty() && openid.isEmpty()) {
                Map<String, String> wxResult = getWxOpenid(code, storeId);
                if (wxResult.containsKey("openid")) {
                    openid = wxResult.get("openid");
                }
            }

            // 获取用户信息（从小程序授权登录获取）
            Map<String, Object> userInfo = new LinkedHashMap<>();
            userInfo.put("openid", openid);
            userInfo.put("nickname", body.get("nickname") != null ? body.get("nickname") : "微信用户");
            userInfo.put("avatar", body.get("avatar") != null ? body.get("avatar") : "");
            userInfo.put("phone", body.get("phone") != null ? body.get("phone") : "");
            userInfo.put("loginTime", System.currentTimeMillis());

            // 更新token状态
            data.put("status", "CONFIRMED");
            data.put("userInfo", userInfo);

            // 生成用户token（用于后续API调用）
            String userToken = UUID.randomUUID().toString().replace("-", "");
            data.put("userToken", userToken);

            r.put("success", true);
            r.put("userToken", userToken);
            r.put("userInfo", userInfo);
            r.put("message", "登录成功");
        } catch (Exception e) {
            e.printStackTrace();
            r.put("success", false);
            r.put("message", "登录失败: " + e.getClass().getSimpleName() + ": " + e.getMessage());
        }
        return r;
    }

    /**
     * 通过微信code换取openid
     */
    private Map<String, String> getWxOpenid(String code, Long storeId) {
        Map<String, String> result = new HashMap<>();
        try {
            // 从店铺配置读取小程序AppID和AppSecret
            String appId = "";
            String appSecret = "";
            if (storeId != null) {
                Optional<StoreConfig> appIdCfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, "miniapp_app_id");
                if (appIdCfg.isPresent() && appIdCfg.get().getConfigValue() != null) {
                    appId = appIdCfg.get().getConfigValue();
                }
                Optional<StoreConfig> secretCfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, "miniapp_app_secret");
                if (secretCfg.isPresent() && secretCfg.get().getConfigValue() != null) {
                    appSecret = secretCfg.get().getConfigValue();
                }
            }

            if (appId.isEmpty() || appSecret.isEmpty()) {
                result.put("error", "小程序AppID或AppSecret未配置");
                return result;
            }

            // 调用微信jscode2session接口
            String urlStr = String.format(
                "https://api.weixin.qq.com/sns/jscode2session?appid=%s&secret=%s&js_code=%s&grant_type=authorization_code",
                appId, appSecret, code
            );

            URL url = new URL(urlStr);
            HttpURLConnection conn = (HttpURLConnection) url.openConnection();
            conn.setRequestMethod("GET");
            conn.setConnectTimeout(5000);
            conn.setReadTimeout(5000);

            BufferedReader reader = new BufferedReader(new InputStreamReader(conn.getInputStream(), "UTF-8"));
            StringBuilder response = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                response.append(line);
            }
            reader.close();
            conn.disconnect();

            // 简单解析JSON（实际项目建议用Jackson/Gson）
            String jsonStr = response.toString();
            if (jsonStr.contains("openid")) {
                int openidStart = jsonStr.indexOf("\"openid\":\"") + 10;
                int openidEnd = jsonStr.indexOf("\"", openidStart);
                if (openidStart > 10 && openidEnd > openidStart) {
                    result.put("openid", jsonStr.substring(openidStart, openidEnd));
                }
            }
            if (jsonStr.contains("session_key")) {
                int keyStart = jsonStr.indexOf("\"session_key\":\"") + 15;
                int keyEnd = jsonStr.indexOf("\"", keyStart);
                if (keyStart > 15 && keyEnd > keyStart) {
                    result.put("session_key", jsonStr.substring(keyStart, keyEnd));
                }
            }
            if (jsonStr.contains("errcode")) {
                result.put("error", jsonStr);
            }
        } catch (Exception e) {
            e.printStackTrace();
            result.put("error", e.getMessage());
        }
        return result;
    }

    /**
     * 查询登录状态
     */
    @GetMapping("/status")
    public Map<String, Object> status(@RequestParam String token) {
        Map<String, Object> r = new LinkedHashMap<>();
        try {
            Map<String, Object> data = tokenStore.get(token);
            if (data == null) {
                r.put("success", true);
                r.put("status", "NOT_FOUND");
                r.put("message", "token不存在");
                return r;
            }

            // 检查是否过期
            long createTime = (Long) data.get("createTime");
            if (System.currentTimeMillis() - createTime > TOKEN_EXPIRE_MS) {
                data.put("status", "EXPIRED");
                r.put("success", true);
                r.put("status", "EXPIRED");
                r.put("message", "token已过期");
                return r;
            }

            String status = (String) data.get("status");
            r.put("success", true);
            r.put("status", status);
            r.put("userInfo", data.get("userInfo"));
            r.put("userToken", data.get("userToken"));
            r.put("message", "查询成功");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "查询失败: " + e.getMessage());
        }
        return r;
    }

    /**
     * 清理过期token
     */
    private void cleanExpiredTokens() {
        long now = System.currentTimeMillis();
        Iterator<Map.Entry<String, Map<String, Object>>> it = tokenStore.entrySet().iterator();
        while (it.hasNext()) {
            Map.Entry<String, Map<String, Object>> entry = it.next();
            long createTime = (Long) entry.getValue().get("createTime");
            if (now - createTime > TOKEN_EXPIRE_MS) {
                it.remove();
            }
        }
    }
}
