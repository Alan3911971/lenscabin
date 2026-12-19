package com.lenscabin.api.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.api.service.KioskSessionService;
import com.lenscabin.api.service.WechatApiClient;
import com.lenscabin.common.audit.AuditLogger;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 试戴机扫码登录 - kiosk session 接口
 * <ul>
 *   <li>POST /api/v1/kiosk/session              创建会话 + 微信小程序码（scene=kiosk:{sessionId}）</li>
 *   <li>GET  /api/v1/kiosk/session/{id}         查询会话状态（WAITING/CONFIRMED/EXPIRED）</li>
 *   <li>POST /api/v1/kiosk/session/{id}/confirm 小程序端确认登录（置 CONFIRMED）</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-16
 */
@RestController
@RequestMapping("/api/v1/kiosk/session")
public class ApiKioskController {

    private final KioskSessionService kioskSessionService;
    private final WechatApiClient wechatApiClient;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final ObjectMapper json = new ObjectMapper();

    public ApiKioskController(KioskSessionService kioskSessionService,
                              WechatApiClient wechatApiClient,
                              StoreWechatConfigRepository wechatConfigRepo) {
        this.kioskSessionService = kioskSessionService;
        this.wechatApiClient = wechatApiClient;
        this.wechatConfigRepo = wechatConfigRepo;
    }

    /**
     * 创建试戴机扫码会话并生成小程序码
     * 请求: {"storeId": 1}
     * 响应: {"success":true, "sessionId":"...", "qrcodeBase64":"..."} | {"success":false, "error":"..."}
     */
    @PostMapping
    public ResponseEntity<Map<String, Object>> createSession(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        Object storeIdObj = body.get("storeId");
        if (storeIdObj == null) {
            r.put("success", false);
            r.put("error", "缺少 storeId");
            return ResponseEntity.badRequest().body(r);
        }
        Long storeId;
        try {
            storeId = Long.valueOf(String.valueOf(storeIdObj).trim());
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "storeId 格式错误");
            return ResponseEntity.badRequest().body(r);
        }

        // 1. 门店微信小程序配置校验（无配置明确报错）
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        if (cfg == null || isBlank(cfg.getMiniAppId()) || isBlank(cfg.getMiniAppSecret())) {
            r.put("success", false);
            r.put("error", "门店未配置微信小程序 appId/secret");
            return ResponseEntity.ok(r);
        }

        // 2. 创建会话
        String sessionId = kioskSessionService.createSession(storeId);

        // 3. 获取小程序 access_token 并生成小程序码（getwxacodeunlimit）
        try {
            String token = wechatApiClient.getMiniAccessToken(storeId);
            if (token == null) {
                r.put("success", false);
                r.put("error", "获取小程序 access_token 失败，请检查门店小程序配置");
                return ResponseEntity.ok(r);
            }
            Map<String, Object> codeBody = new LinkedHashMap<>();
            codeBody.put("scene", "kiosk:" + sessionId);
            codeBody.put("page", KioskSessionService.confirmPage());
            codeBody.put("width", 430);
            codeBody.put("check_path", false);
            byte[] img = wechatApiClient.postWithMiniTokenBytes(storeId, "/wxa/getwxacodeunlimit",
                    json.writeValueAsString(codeBody));
            if (img == null || img.length == 0) {
                r.put("success", false);
                r.put("error", "生成小程序码失败（微信无响应）");
                return ResponseEntity.ok(r);
            }
            // 微信接口失败时返回 JSON {errcode, errmsg}，成功时返回图片字节流
            int probe = Math.min(32, img.length);
            String head = new String(img, 0, probe, StandardCharsets.UTF_8).trim();
            if (head.startsWith("{")) {
                String err = new String(img, StandardCharsets.UTF_8);
                r.put("success", false);
                r.put("error", "生成小程序码失败: " + err);
                return ResponseEntity.ok(r);
            }
            String qrcodeBase64 = Base64.getEncoder().encodeToString(img);
            AuditLogger.audit(AuditLogger.Module.SITE, "kiosk.session.create", null, "kiosk:" + sessionId,
                    AuditLogger.Result.SUCCESS, null, "store", String.valueOf(storeId), null, null);
            r.put("success", true);
            r.put("sessionId", sessionId);
            r.put("qrcodeBase64", qrcodeBase64);
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "生成小程序码异常: " + e.getMessage());
            return ResponseEntity.ok(r);
        }
    }

    /**
     * 查询会话状态
     * 响应: {"success":true, "status":"WAITING|CONFIRMED|EXPIRED", "user":{nickname, avatar}(CONFIRMED时)}
     */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> getSession(@PathVariable String id) {
        Map<String, Object> r = kioskSessionService.getSnapshot(id);
        r.put("success", true);
        return ResponseEntity.ok(r);
    }

    /**
     * 小程序端确认登录
     * 请求: {"code":"wx.login 的 code", "openid":"可选，传入则优先使用", "userId":123, "nickname":"...", "avatar":"..."}
     * 响应: {"success":true, "status":"CONFIRMED", "userToken":"...", "user":{nickname, avatar}} | {"success":false, "error":"..."}
     */
    @PostMapping("/{id}/confirm")
    public ResponseEntity<Map<String, Object>> confirm(@PathVariable String id,
                                                       @RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        String openid = body.get("openid") != null ? String.valueOf(body.get("openid")) : null;
        String code = body.get("code") != null ? String.valueOf(body.get("code")) : null;

        // 未显式传 openid 时，用小程序 wx.login 的 code 换取 openid
        if ((openid == null || openid.isBlank()) && code != null && !code.isBlank()) {
            openid = wechatApiClient.code2Openid(kioskSessionService.getStoreId(id), code);
            if (openid == null) {
                r.put("success", false);
                r.put("error", "登录凭证校验失败，请重试");
                return ResponseEntity.ok(r);
            }
        }

        Long userId = null;
        if (body.get("userId") != null) {
            try {
                userId = Long.valueOf(String.valueOf(body.get("userId")).trim());
            } catch (Exception ignored) {
                // userId 可选，解析失败置 null
            }
        }
        String nickname = body.get("nickname") != null ? String.valueOf(body.get("nickname")) : null;
        String avatar = body.get("avatar") != null ? String.valueOf(body.get("avatar")) : null;
        boolean ok = kioskSessionService.confirm(id, openid, userId, nickname, avatar);
        if (!ok) {
            r.put("success", false);
            r.put("error", "会话不存在或已过期");
            return ResponseEntity.ok(r);
        }
        AuditLogger.audit(AuditLogger.Module.SITE, "kiosk.session.confirm", userId, "kiosk:" + id,
                AuditLogger.Result.SUCCESS, null, "user", userId != null ? String.valueOf(userId) : null, null, null);
        r.put("success", true);
        r.put("status", "CONFIRMED");
        Map<String, Object> snap = kioskSessionService.getSnapshot(id);
        if (snap.get("userToken") != null) {
            r.put("userToken", snap.get("userToken"));
        }
        if (snap.get("user") != null) {
            r.put("user", snap.get("user"));
        }
        return ResponseEntity.ok(r);
    }

    private static boolean isBlank(String s) {
        return s == null || s.isBlank();
    }
}
