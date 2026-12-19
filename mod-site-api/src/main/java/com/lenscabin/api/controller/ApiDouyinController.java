package com.lenscabin.api.controller;

import com.lenscabin.api.service.DouyinMiniProgramService;
import com.lenscabin.api.service.SiteTokenService;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.MemberWalletRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.math.BigDecimal;
import java.util.HashMap;
import java.util.Map;

/**
 * 抖音小程序接口
 *
 * 路径前缀 /api/v1/douyin，与抖音小程序前端（douyin-miniapp）调用一致。
 * 登录 openid 以 dy_ 前缀隔离，微信小程序端（/api/v1/wechat）不受影响。
 */
@RestController
@RequestMapping("/api/v1/douyin")
public class ApiDouyinController {

    private static final Logger log = LoggerFactory.getLogger(ApiDouyinController.class);

    private final DouyinMiniProgramService douyinService;
    private final StoreMemberRepository storeMemberRepo;
    private final MemberWalletRepository memberWalletRepo;
    private final SiteTokenService siteTokenService;

    public ApiDouyinController(DouyinMiniProgramService douyinService,
                               StoreMemberRepository storeMemberRepo,
                               MemberWalletRepository memberWalletRepo,
                               SiteTokenService siteTokenService) {
        this.douyinService = douyinService;
        this.storeMemberRepo = storeMemberRepo;
        this.memberWalletRepo = memberWalletRepo;
        this.siteTokenService = siteTokenService;
    }

    /**
     * 2026-10-21 G3：给登录结果补发后端签名的 token（与 ApiWechatController.withToken 同语义）。
     * 只能从后端签发，前端禁止自拼 site_{userId}_{ts}（规矩 108）。
     */
    private Map<String, Object> withToken(Map<String, Object> result) {
        if (result == null) return null;
        if (Boolean.TRUE.equals(result.get("success")) && result.get("userId") != null) {
            try {
                Long userId = ((Number) result.get("userId")).longValue();
                result.put("token", siteTokenService.issue(userId));
            } catch (Exception ignored) {
                // 签发失败不能让登录整体失败
            }
        }
        return result;
    }

    /**
     * 抖音小程序登录 — 用 tt.login 的 code 换取 openid
     * POST /api/v1/douyin/mini-login
     * { "code": "xxx", "storeId": 1, "avatar": "xxx", "nickName": "xxx" }
     */
    @PostMapping("/mini-login")
    public ResponseEntity<Map<String, Object>> miniLogin(@RequestBody Map<String, Object> body) {
        String code = (String) body.getOrDefault("code", "");
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String avatar = (String) body.getOrDefault("avatar", "");
        String nickName = (String) body.getOrDefault("nickName", "");

        if (code.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "code 不能为空"));
        }

        Map<String, Object> result = douyinService.login(storeId, code);
        // 保存头像和昵称到用户档案
        if (Boolean.TRUE.equals(result.get("success")) && result.get("userId") != null) {
            Long userId = ((Number) result.get("userId")).longValue();
            douyinService.updateUserProfile(userId, avatar, nickName);
        }
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(withToken(result));
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 抖音手机号授权绑定
     * POST /api/v1/douyin/mini-phone
     * { "code": "getPhoneNumber返回的code", "storeId": 1, "openid": "dy_xxx" }
     */
    @PostMapping("/mini-phone")
    public ResponseEntity<Map<String, Object>> miniPhone(@RequestBody Map<String, Object> body) {
        String code = (String) body.getOrDefault("code", "");
        String openid = (String) body.getOrDefault("openid", "");
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;

        if (code.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "code 不能为空"));
        }

        Map<String, Object> result = douyinService.bindPhone(storeId, code, openid);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(withToken(result));
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 抖音小程序会员钱包与积分
     * GET /api/v1/douyin/wallet?openid=dy_xxx&storeId=1
     */
    @GetMapping("/wallet")
    public ResponseEntity<Map<String, Object>> wallet(@RequestParam String openid,
                                                      @RequestParam(value = "storeId", defaultValue = "1") Long storeId) {
        Map<String, Object> r = new HashMap<>();
        if (openid == null || openid.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid 不能为空"));
        }
        StoreMember member = storeMemberRepo.findByStoreIdAndWechatOpenid(storeId, openid).orElse(null);
        if (member == null) {
            r.put("success", true);
            r.put("exists", false);
            r.put("cashBalance", BigDecimal.ZERO);
            r.put("bonusBalance", BigDecimal.ZERO);
            r.put("frozenBalance", BigDecimal.ZERO);
            r.put("totalBalance", BigDecimal.ZERO);
            r.put("points", 0);
            return ResponseEntity.ok(r);
        }
        MemberWallet wallet = memberWalletRepo.findByMemberIdAndStoreId(member.getId(), storeId).orElse(null);
        r.put("success", true);
        r.put("exists", true);
        r.put("cashBalance", wallet != null ? wallet.getCashBalance() : BigDecimal.ZERO);
        r.put("bonusBalance", wallet != null ? wallet.getBonusBalance() : BigDecimal.ZERO);
        r.put("frozenBalance", wallet != null ? wallet.getFrozenBalance() : BigDecimal.ZERO);
        r.put("totalBalance", wallet != null ? wallet.getTotalBalance() : BigDecimal.ZERO);
        r.put("points", member.getPoints() != null ? member.getPoints() : 0);
        return ResponseEntity.ok(r);
    }

    /**
     * 抖音小程序码（知遇推广 / 门店入口）
     * GET /api/v1/douyin/promo-qrcode?userId=123&amp;width=430
     *
     * <p>返回 image/png，前端直接当图片 src 用，扫码可打开抖音小程序并带上启动参数。
     * 不传 path 时默认拼 pages/scan-tryon/index?uid={userId}。</p>
     */
    @GetMapping("/promo-qrcode")
    public ResponseEntity<byte[]> promoQrCode(@RequestParam(required = false) Long userId,
                                              @RequestParam(required = false) String path,
                                              @RequestParam(defaultValue = "430") int width) {
        String pagePath = (path != null && !path.isBlank())
                ? path
                : ("pages/scan-tryon/index" + (userId != null ? ("?uid=" + userId) : ""));
        try {
            byte[] png = douyinService.createMiniProgramQrCode(pagePath, width);
            return ResponseEntity.ok()
                    .header("Content-Type", "image/png")
                    .header("Cache-Control", "public, max-age=300")
                    .body(png);
        } catch (Exception e) {
            log.warn("[Douyin] promo-qrcode 生成失败 path={} err={}", pagePath, e.getMessage());
            return ResponseEntity.status(502).build();
        }
    }

    /**
     * 抖音小程序头像上传
     * POST /api/v1/douyin/avatar-upload (multipart/form-data)
     * 字段：file=头像图片, openid=用户openid
     */
    @PostMapping("/avatar-upload")
    public ResponseEntity<Map<String, Object>> avatarUpload(
            @RequestParam(value = "file", required = false) MultipartFile file,
            @RequestParam(value = "openid", required = false) String openid) {
        Map<String, Object> result = douyinService.uploadAvatar(openid, file);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(result);
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 抖音小程序更新昵称
     * POST /api/v1/douyin/update-nickname { "openid": "dy_xxx", "nickName": "xxx" }
     */
    @PostMapping("/update-nickname")
    public ResponseEntity<Map<String, Object>> updateNickname(@RequestBody Map<String, Object> body) {
        String openid = (String) body.getOrDefault("openid", "");
        String nickName = (String) body.getOrDefault("nickName", "");
        if (openid.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid 不能为空"));
        }
        Map<String, Object> result = douyinService.updateNickname(openid, nickName);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(result);
        }
        return ResponseEntity.badRequest().body(result);
    }
}
