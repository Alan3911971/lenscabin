package com.lenscabin.api.service;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.net.URI;
import java.net.URLEncoder;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 抖音小程序服务
 *
 * 登录（code2session）、获取手机号（phone）
 * 头像/昵称更新复用 {@link WechatMiniProgramService}（按 openid 通用）
 *
 * 抖音 openid 以 "dy_" 前缀存储于 lc_user.openid，与微信 openid 隔离，不冲突。
 * 配置来源：application.yml 的 app.douyin.appid / app.douyin.secret（单店默认；
 * 多店扩展后续可迁移到 lc_store_douyin_config）。
 */
@Service
public class DouyinMiniProgramService {

    private static final Logger log = LoggerFactory.getLogger(DouyinMiniProgramService.class);

    /** 抖音 code2session */
    private static final String JSCODE2SESSION_URL = "https://developer.toutiao.com/api/apps/v2/jscode2session";
    /** 抖音获取手机号 */
    private static final String PHONE_URL = "https://developer.toutiao.com/api/apps/v2/phone";
    /** 抖音 v2 access_token（client_credential） */
    private static final String TOKEN_URL = "https://developer.toutiao.com/api/apps/v2/token";
    /** 抖音生成小程序码 */
    private static final String QRCODE_URL = "https://developer.toutiao.com/api/apps/qrcode";
    /** 抖音 openid 前缀（与微信 openid 隔离） */
    public static final String DY_PREFIX = "dy_";

    private final UserRepository customerRepo;
    private final StoreMemberRepository storeMemberRepo;
    private final WechatMiniProgramService wechatMiniService;
    private final HttpClient httpClient;
    private final ObjectMapper json = new ObjectMapper();

    /** access_token 缓存：抖音有效期 7200s，提前 5 分钟刷新，避免每次生成码都调 token 接口被限频 */
    private volatile String accessToken;
    private volatile long accessTokenExpireAt;

    @Value("${app.douyin.appid:}")
    private String douyinAppId;

    @Value("${app.douyin.secret:}")
    private String douyinAppSecret;

    public DouyinMiniProgramService(UserRepository customerRepo,
                                    StoreMemberRepository storeMemberRepo,
                                    WechatMiniProgramService wechatMiniService) {
        this.customerRepo = customerRepo;
        this.storeMemberRepo = storeMemberRepo;
        this.wechatMiniService = wechatMiniService;
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(10))
                .build();
    }

    /**
     * 抖音小程序登录 — 用 tt.login 的 code 换取 openid
     *
     * <p>session_key 属抖音下发的会话密钥，仅允许服务端持有，<b>不得</b>写入返回值、
     * HTTP 响应或日志。</p>
     *
     * @param storeId 门店ID
     * @param code    tt.login 返回的临时 code（或 anonymous_code）
     * @return 登录结果（openid 带 dy_ 前缀, userId, user）
     */
    public Map<String, Object> login(Long storeId, String code) {
        Map<String, Object> result = new HashMap<>();
        if (douyinAppId == null || douyinAppId.isBlank() || douyinAppSecret == null || douyinAppSecret.isBlank()) {
            log.warn("[DouyinMini] 抖音小程序未配置 appid/secret（application.yml app.douyin.*）");
            result.put("success", false);
            result.put("error", "抖音小程序未配置");
            return result;
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("appid", douyinAppId);
            payload.put("secret", douyinAppSecret);
            payload.put("code", code);
            payload.put("anonymous_code", code); // 兼容宿主未登录场景

            String resp = postJson(JSCODE2SESSION_URL, payload);
            var tree = json.readTree(resp);

            // 抖音 v2 接口：成功 errno=0（部分版本 errcode=0），openid 在 data 内
            boolean ok = isDyOk(tree);
            if (!ok || !tree.path("data").has("openid")) {
                String msg = tree.has("message") ? tree.get("message").asText()
                        : tree.has("errmsg") ? tree.get("errmsg").asText() : "未知错误";
                log.error("[DouyinMini] code2session 失败 resp={}", resp);
                result.put("success", false);
                result.put("error", "抖音登录失败: " + msg);
                return result;
            }

            String rawOpenid = tree.path("data").path("openid").asText("");
            if (rawOpenid.isBlank()) {
                result.put("success", false);
                result.put("error", "抖音登录失败: 未获取到 openid");
                return result;
            }
            String openid = DY_PREFIX + rawOpenid;

            // 查找或创建用户
            User profile = customerRepo.findByOpenid(openid).orElse(null);
            if (profile == null) {
                profile = new User();
                profile.setOpenid(openid);
                profile.setRole("CUSTOMER");
                profile.setStatus("ACTIVE");
                profile.setPassword("$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy");
                profile.setSiteId(storeId);
                profile.setLastVisitAt(LocalDateTime.now());
                profile.setCreatedAt(LocalDateTime.now());
                profile = customerRepo.save(profile);
            } else {
                profile.setLastVisitAt(LocalDateTime.now());
                if (profile.getSiteId() == null) {
                    profile.setSiteId(storeId);
                }
                customerRepo.save(profile);
            }

            // 同步到会员表 lc_store_member（openid 字段带 dy_ 前缀存于 wechatOpenid 列）
            StoreMember member = storeMemberRepo.findByStoreIdAndUserId(storeId, profile.getId()).orElse(null);
            if (member == null) {
                member = new StoreMember();
                member.setStoreId(storeId);
                member.setUserId(profile.getId());
                member.setWechatOpenid(openid);
                member.setChannel("ONLINE");
                member.setMemberLevel("NORMAL");
                member.setPoints(0);
                member.setStatus("ACTIVE");
                member.setCreatedAt(LocalDateTime.now());
            }
            // MEMBER-NAME-002（B 档）：昵称只进独立槽位，不写 name（name 只存商家录入的真名）
            // 抖音 openid 带 dy_ 前缀、共用 wechatOpenid/wechatNickname 列属既有设计，见 login 上方注释
            if (profile.getNickname() != null && !profile.getNickname().isEmpty()) {
                member.setWechatNickname(profile.getNickname());
            }
            if (profile.getAvatar() != null && !profile.getAvatar().isBlank()) {
                member.setWechatAvatar(profile.getAvatar());
            }
            if (profile.getPhone() != null && !profile.getPhone().isEmpty()) {
                member.setPhone(profile.getPhone());
            }
            member.setLastVisitAt(LocalDateTime.now());
            member.setUpdatedAt(LocalDateTime.now());
            storeMemberRepo.save(member);

            result.put("success", true);
            result.put("openid", openid);
            // session_key 不下发：仅服务端持有，响应只给 openid/userId/user
            result.put("userId", profile.getId());
            result.put("user", wechatMiniService.buildUserInfoPublic(profile));
            return result;

        } catch (Exception e) {
            log.error("[DouyinMini] 登录异常: {}", e.getMessage());
            result.put("success", false);
            result.put("error", "登录异常: " + e.getMessage());
            return result;
        }
    }

    /**
     * 抖音手机号授权绑定 — 用 getPhoneNumber 返回的 code 换取手机号并绑定用户
     *
     * @param storeId 门店ID
     * @param code    getPhoneNumber 返回的临时 code
     * @param openid  用户 openid（dy_ 前缀，从本地登录态获取）
     * @return 绑定结果（phone）
     */
    public Map<String, Object> bindPhone(Long storeId, String code, String openid) {
        Map<String, Object> result = new HashMap<>();
        if (code == null || code.isBlank()) {
            result.put("success", false);
            result.put("error", "code 不能为空");
            return result;
        }
        if (openid == null || openid.isBlank()) {
            result.put("success", false);
            result.put("error", "openid 不能为空");
            return result;
        }
        try {
            Map<String, Object> payload = new HashMap<>();
            payload.put("appid", douyinAppId);
            payload.put("secret", douyinAppSecret);
            payload.put("code", code);

            String resp = postJson(PHONE_URL, payload);
            var tree = json.readTree(resp);
            if (!isDyOk(tree) || !tree.path("data").has("phone_number")) {
                String msg = tree.has("message") ? tree.get("message").asText()
                        : tree.has("errmsg") ? tree.get("errmsg").asText() : "未知错误";
                log.error("[DouyinMini] phone 失败 resp={}", resp);
                result.put("success", false);
                result.put("error", "获取手机号失败: " + msg);
                return result;
            }

            String phone = tree.path("data").path("phone_number").asText("");
            if (phone.isBlank()) {
                result.put("success", false);
                result.put("error", "未获取到手机号");
                return result;
            }

            // 先检查该手机号是否已存在用户（合并逻辑，与微信端一致）
            // ★ 2026-11-17 修正：原来查 findBySiteIdAndUsername(storeId, phone)，
            // 但 lc_user.username 在小程序注册链路基本为 NULL（手机号在 phone 列），
            // 查不到 → 同手机号第二个抖音账号授权时撞 lc_user.uk_phone 唯一索引抛 500。
            User existingUser = customerRepo.findBySiteIdAndPhone(storeId, phone).orElse(null);
            if (existingUser == null) {
                existingUser = customerRepo.findByPhone(phone).orElse(null);
            }
            User profile = customerRepo.findByOpenid(openid).orElse(null);
            if (profile == null) {
                result.put("success", false);
                result.put("error", "用户不存在");
                return result;
            }

            if (existingUser != null && !existingUser.getId().equals(profile.getId())) {
                // 手机号已存在：把抖音 openid 合并到已存在用户，删除当前重复记录
                existingUser.setOpenid(openid);
                existingUser.setPhone(phone);
                existingUser.setSiteId(storeId);
                existingUser.setLastVisitAt(LocalDateTime.now());
                customerRepo.save(existingUser);

                StoreMember member = storeMemberRepo.findByStoreIdAndUserId(storeId, existingUser.getId()).orElse(null);
                if (member == null) {
                    member = new StoreMember();
                    member.setStoreId(storeId);
                    member.setUserId(existingUser.getId());
                    member.setPhone(phone);
                    member.setWechatOpenid(openid);
                    member.setChannel("ONLINE");
                    member.setMemberLevel("NORMAL");
                    member.setPoints(0);
                    member.setStatus("ACTIVE");
                    member.setCreatedAt(LocalDateTime.now());
                }
                member.setLastVisitAt(LocalDateTime.now());
                member.setUpdatedAt(LocalDateTime.now());
                storeMemberRepo.save(member);

                customerRepo.delete(profile);

                result.put("success", true);
                result.put("phone", phone);
                result.put("openid", openid);
                result.put("userId", existingUser.getId());
                return result;
            }

            // 正常更新手机号
            profile.setPhone(phone);
            profile.setSiteId(storeId);
            customerRepo.save(profile);

            StoreMember member = storeMemberRepo.findByStoreIdAndUserId(storeId, profile.getId()).orElse(null);
            if (member == null) {
                member = new StoreMember();
                member.setStoreId(storeId);
                member.setUserId(profile.getId());
                member.setWechatOpenid(openid);
                member.setChannel("ONLINE");
                member.setMemberLevel("NORMAL");
                member.setPoints(0);
                member.setStatus("ACTIVE");
                member.setCreatedAt(LocalDateTime.now());
            }
            member.setPhone(phone);
            // MEMBER-NAME-002：绑手机不再无条件用昵称覆盖 name（会冲掉商家录入的真名）
            if (profile.getNickname() != null && !profile.getNickname().isEmpty()) {
                member.setWechatNickname(profile.getNickname());
            }
            member.setLastVisitAt(LocalDateTime.now());
            member.setUpdatedAt(LocalDateTime.now());
            storeMemberRepo.save(member);

            result.put("success", true);
            result.put("phone", phone);
            result.put("openid", openid);
            result.put("userId", profile.getId());
            return result;

        } catch (Exception e) {
            log.error("[DouyinMini] 手机号绑定异常: {}", e.getMessage());
            result.put("success", false);
            result.put("error", "绑定异常: " + e.getMessage());
            return result;
        }
    }

    /**
     * 更新头像/昵称 — 复用微信端通用逻辑（按 openid 查找用户，dy_ 前缀同样适用）
     */
    public void updateUserProfile(Long userId, String avatar, String nickName) {
        wechatMiniService.updateUserProfile(userId, avatar, nickName);
    }

    /**
     * 上传头像 — 复用微信端通用逻辑
     */
    public Map<String, Object> uploadAvatar(String openid, MultipartFile file) {
        return wechatMiniService.uploadAvatar(openid, file);
    }

    /**
     * 更新昵称 — 复用微信端通用逻辑
     */
    public Map<String, Object> updateNickname(String openid, String nickname) {
        return wechatMiniService.updateNickname(openid, nickname);
    }

    // ====== 私有方法 ======

    /**
     * 生成抖音小程序码
     *
     * <p>与微信 wxacode 不同，抖音走 developer.toutiao.com/api/apps/qrcode，成功时直接返回 PNG
     * 二进制（Content-Type: image/png）；参数错误时返回 JSON（errcode 40014 bad params）。
     * 注意 {@code appname} 是「在哪个字节系 App 里打开」（douyin/toutiao/all），不是小程序名称；
     * {@code path} 必须整体 URL 编码（含 ? 与 =），否则接口直接 400。</p>
     *
     * @param pagePath 形如 pages/scan-tryon/index?uid=123（不带前导 /）
     * @param width    像素宽度，抖音限定 280~1280
     * @return PNG 字节；失败抛异常由调用方转成错误响应
     */
    public byte[] createMiniProgramQrCode(String pagePath, int width) throws Exception {
        if (douyinAppId == null || douyinAppId.isBlank() || douyinAppSecret == null || douyinAppSecret.isBlank()) {
            throw new IllegalStateException("抖音小程序未配置 appid/secret");
        }
        if (pagePath == null || pagePath.isBlank() || pagePath.startsWith("/")) {
            throw new IllegalArgumentException("pagePath 不能为空且不能以 / 开头");
        }
        int w = Math.max(280, Math.min(1280, width <= 0 ? 430 : width));

        Map<String, Object> payload = new HashMap<>();
        payload.put("access_token", getAccessToken());
        payload.put("appname", "douyin");
        payload.put("path", URLEncoder.encode(pagePath, StandardCharsets.UTF_8));
        payload.put("width", w);
        payload.put("set_icon", true);

        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(QRCODE_URL))
                .timeout(Duration.ofSeconds(15))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<byte[]> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofByteArray());
        byte[] body = resp.body();
        String contentType = resp.headers().firstValue("Content-Type").orElse("");
        if (resp.statusCode() != 200 || body == null || !contentType.toLowerCase().contains("image")) {
            String text = body == null ? "" : new String(body, StandardCharsets.UTF_8);
            log.error("[DouyinMini] 生成小程序码失败 status={} ct={} body={}", resp.statusCode(), contentType, text);
            throw new IllegalStateException("抖音小程序码生成失败: " + text);
        }
        return body;
    }

    /** access_token：缓存到过期前 5 分钟；并发下多取一次可接受，抖音不因此报错 */
    private synchronized String getAccessToken() throws Exception {
        long now = System.currentTimeMillis();
        if (accessToken != null && now < accessTokenExpireAt - 300_000L) {
            return accessToken;
        }
        Map<String, Object> payload = new HashMap<>();
        payload.put("appid", douyinAppId);
        payload.put("secret", douyinAppSecret);
        payload.put("grant_type", "client_credential");
        String resp = postJson(TOKEN_URL, payload);
        var tree = json.readTree(resp);
        String token = tree.path("data").path("access_token").asText("");
        if (!isDyOk(tree) || token.isBlank()) {
            log.error("[DouyinMini] 获取 access_token 失败 resp={}", resp);
            throw new IllegalStateException("抖音 access_token 获取失败");
        }
        long expires = tree.path("data").path("expires_in").asLong(7200);
        accessToken = token;
        accessTokenExpireAt = now + expires * 1000L;
        return accessToken;
    }

    private String postJson(String url, Map<String, Object> payload) throws Exception {
        HttpRequest req = HttpRequest.newBuilder()
                .uri(URI.create(url))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(json.writeValueAsString(payload), StandardCharsets.UTF_8))
                .build();
        HttpResponse<String> resp = httpClient.send(req, HttpResponse.BodyHandlers.ofString());
        return resp.body();
    }

    /** 抖音接口成功判定：errno=0 / err_no=0（token 接口用下划线）/ errcode=0 */
    private boolean isDyOk(com.fasterxml.jackson.databind.JsonNode tree) {
        if (tree == null) return false;
        if (tree.has("errno")) return tree.get("errno").asInt() == 0;
        if (tree.has("err_no")) return tree.get("err_no").asInt() == 0;
        if (tree.has("errcode")) return tree.get("errcode").asInt() == 0;
        return tree.path("data").has("openid") || tree.path("data").has("phone_number");
    }
}
