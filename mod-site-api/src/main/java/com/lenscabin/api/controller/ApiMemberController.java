package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatApiClient;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.StoreMemberRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * C端 - 会员码API（供店员端 App / 门店后台扫码识别顾客）
 *
 * 设计口径（2026-10-20 用户确认）：
 * 码里带明文手机号，scene = "m:" + 手机号，落地页 pages/member/member。
 * 店员扫到号码后走的是已有的 search-member?phone= 查询链路，手输与扫码同一条路，
 * 不新造查询接口、不建新表、不改 APK。
 *
 * 鉴权口径与既有 /api/v1/wechat/wallet 一致（openid + storeId 参数定位会员），
 * 未绑定会员（openid 无对应 lc_store_member）时如实返回 404 语义，不伪造手机号。
 */
@RestController
@RequestMapping("/api/v1/member")
public class ApiMemberController {

    private final StoreMemberRepository storeMemberRepo;
    private final WechatApiClient wechatApiClient;

    public ApiMemberController(StoreMemberRepository storeMemberRepo,
                               WechatApiClient wechatApiClient) {
        this.storeMemberRepo = storeMemberRepo;
        this.wechatApiClient = wechatApiClient;
    }

    /**
     * 生成我的会员码（被别人扫）
     * GET /api/v1/member/qrcode?openid=xxx&storeId=1
     *
     * 返回：qrcodeBase64（小程序码 data URI）、phone（明文手机号，供店员手输/扫枪兜底）、
     * maskPhone（遮蔽展示）、memberName、points。
     */
    @GetMapping("/qrcode")
    public ResponseEntity<Map<String, Object>> qrcode(
            @RequestParam(value = "openid", required = false) String openid,
            @RequestParam(value = "storeId", defaultValue = "1") Long storeId) {
        Map<String, Object> r = new HashMap<>();

        // 小程序端登录后本地缓存 openid，直接传入；口径与既有 /api/v1/wechat/wallet 一致
        String resolved = openid;
        if (resolved == null || resolved.isBlank()) {
            r.put("success", false);
            r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }

        StoreMember member = storeMemberRepo.findByStoreIdAndWechatOpenid(storeId, resolved).orElse(null);
        if (member == null) {
            r.put("success", false);
            r.put("error", "你还没有绑定门店会员，到店登记一次即可生成会员码");
            return ResponseEntity.status(404).body(r);
        }
        String phone = member.getPhone();
        if (phone == null || phone.isBlank()) {
            r.put("success", false);
            r.put("error", "你的会员资料里没有手机号，补全手机号后才能生成会员码");
            return ResponseEntity.badRequest().body(r);
        }

        String scene = "m:" + phone.trim();
        if (scene.length() > 32) {
            // 微信 getwxacodeunlimit 的 scene 上限是 32 字符，手机号最长 11 位+2 前缀，不会触发
            r.put("success", false);
            r.put("error", "scene 超长");
            return ResponseEntity.badRequest().body(r);
        }

        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("scene", scene);
            body.put("page", "pages/member/member");
            body.put("check_path", false);
            body.put("env_version", "release");
            body.put("width", 430);
            String bodyJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            byte[] bytes = wechatApiClient.postWithMiniTokenBytes(storeId, "/wxa/getwxacodeunlimit", bodyJson);
            if (bytes == null || bytes.length == 0) {
                r.put("success", false);
                r.put("error", "小程序码生成失败");
                return ResponseEntity.status(502).body(r);
            }
            if (bytes[0] == (byte) '{') {
                // 微信出错时返回 JSON 文本而不是图片
                r.put("success", false);
                r.put("error", "小程序码生成失败");
                r.put("detail", new String(bytes, StandardCharsets.UTF_8));
                return ResponseEntity.status(502).body(r);
            }
            String base64 = Base64.getEncoder().encodeToString(bytes);
            r.put("success", true);
            r.put("qrcodeBase64", "data:" + detectImageMime(bytes) + ";base64," + base64);
            r.put("scene", scene);
            r.put("page", "pages/member/member");
            r.put("phone", phone.trim());
            r.put("maskPhone", maskPhone(phone.trim()));
            r.put("memberName", MemberNames.of(member));
            r.put("points", member.getPoints() != null ? member.getPoints() : 0);
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "生成异常: " + e.getMessage());
            return ResponseEntity.status(500).body(r);
        }
    }

    /**
     * 根据字节头判定真实图片 MIME。
     * 微信 getwxacodeunlimit 实际返回 JPEG 或 PNG，按实际字节判，不硬编码。
     */
    private String detectImageMime(byte[] bytes) {
        if (bytes != null && bytes.length >= 3
                && (bytes[0] & 0xFF) == 0xFF
                && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF) {
            return "image/jpeg";
        }
        if (bytes != null && bytes.length >= 4
                && (bytes[0] & 0xFF) == 0x89
                && (bytes[1] & 0xFF) == 0x50
                && (bytes[2] & 0xFF) == 0x4E
                && (bytes[3] & 0xFF) == 0x47) {
            return "image/png";
        }
        return "image/jpeg";
    }

    /** 手机号遮蔽：138****8003 */
    private String maskPhone(String phone) {
        if (phone == null || phone.length() < 7) return phone;
        return phone.substring(0, 3) + "****" + phone.substring(phone.length() - 4);
    }
}