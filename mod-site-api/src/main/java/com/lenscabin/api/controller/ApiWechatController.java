package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatMiniProgramService;
import com.lenscabin.api.service.SiteTokenService;
import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.repository.MemberWalletRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import java.math.BigDecimal;
import com.lenscabin.api.service.WechatMpService;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * 微信对接 Controller
 *
 * 小程序登录（真实 jscode2session）、模板消息、客服消息
 * 门店ID 通过请求参数传递，默认为 1
 */
@RestController
@RequestMapping("/api/v1/wechat")
public class ApiWechatController {

    private final WechatMiniProgramService miniProgramService;
    private final WechatMpService mpService;
    private final StoreMemberRepository storeMemberRepo;
    private final MemberWalletRepository memberWalletRepo;
    private final SiteTokenService siteTokenService;

    public ApiWechatController(WechatMiniProgramService miniProgramService,
                               WechatMpService mpService,
                               StoreMemberRepository storeMemberRepo,
                               MemberWalletRepository memberWalletRepo,
                               SiteTokenService siteTokenService) {
        this.miniProgramService = miniProgramService;
        this.mpService = mpService;
        this.storeMemberRepo = storeMemberRepo;
        this.memberWalletRepo = memberWalletRepo;
        this.siteTokenService = siteTokenService;
    }

    /**
     * 登录成功后把后端签发的 token 塞进响应。
     * <p>2026-10-21：小程序原来自己拼 {@code 'site_' + userId + '_' + Date.now()}（无签名可伪造），
     * 改为后端签发；旧客户端读不到 token 字段时仍会降级自拼，兼容期不受影响。
     * @return 原 result（原地修改，方便调用方直接 return）
     */
    private Map<String, Object> withToken(Map<String, Object> result) {
        if (result == null) return null;
        if (Boolean.TRUE.equals(result.get("success")) && result.get("userId") != null) {
            try {
                Long userId = ((Number) result.get("userId")).longValue();
                result.put("token", siteTokenService.issue(userId));
            } catch (Exception e) {
                // 签发失败不能让登录整体失败：前端会降级到旧逻辑，兼容期内仍可用
                org.slf4j.LoggerFactory.getLogger(ApiWechatController.class)
                        .warn("mini login 签发 token 失败 userId={}: {}", result.get("userId"), e.getMessage());
            }
        }
        return result;
    }

    /**
     * 小程序登录 — 用 code 换取 openid/sessionKey
     * POST /api/v1/wechat/mini-login
     * { "code": "xxx", "storeId": 1, "unionId": "xxx" }
     */
    @PostMapping("/mini-login")
    public ResponseEntity<Map<String, Object>> miniLogin(@RequestBody Map<String, Object> body) {
        String code = (String) body.getOrDefault("code", "");
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String unionId = (String) body.getOrDefault("unionId", "");
        String avatar = (String) body.getOrDefault("avatar", "");
        String nickName = (String) body.getOrDefault("nickName", "");
        Long promoterId = null;
        Object promoterObj = body.get("promoterId");
        if (promoterObj != null && !String.valueOf(promoterObj).isBlank()) {
            try {
                promoterId = ((Number) promoterObj).longValue();
            } catch (Exception e) {
                try { promoterId = Long.valueOf(String.valueOf(promoterObj).trim()); } catch (Exception ignored) {}
            }
        }

        if (code.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "code 不能为空"));
        }

        Map<String, Object> result = miniProgramService.login(storeId, code, unionId, promoterId);
        // 保存头像和昵称到用户档案
        if (Boolean.TRUE.equals(result.get("success")) && result.get("userId") != null) {
            Long userId = ((Number) result.get("userId")).longValue();
            miniProgramService.updateUserProfile(userId, avatar, nickName);
        }
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(withToken(result));
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 小程序手机号授权绑定
     * POST /api/v1/wechat/mini-phone
     * { "code": "getPhoneNumber返回的code", "storeId": 1, "openid": "xxx" }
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

        Map<String, Object> result = miniProgramService.bindPhone(storeId, code, openid);
        if (Boolean.TRUE.equals(result.get("success"))) {
            return ResponseEntity.ok(withToken(result));
        }
        return ResponseEntity.badRequest().body(result);
    }

    /**
     * 小程序会员钱包与积分
     * GET /api/v1/wechat/wallet?openid=xxx&storeId=1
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
     * 小程序头像上传
     * POST /api/v1/wechat/avatar-upload (multipart/form-data)
     * 字段：file=头像图片, openid=用户openid
     */
    @PostMapping("/avatar-upload")
    public ResponseEntity<Map<String, Object>> avatarUpload(
            @RequestParam(value = "file", required = false) org.springframework.web.multipart.MultipartFile file,
            @RequestParam(value = "openid", required = false) String openid) {
        if (openid == null || openid.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid 不能为空"));
        }
        if (file == null || file.isEmpty()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "头像文件不能为空"));
        }
        Map<String, Object> r = miniProgramService.uploadAvatar(openid, file);
        if (Boolean.TRUE.equals(r.get("success"))) {
            return ResponseEntity.ok(r);
        }
        return ResponseEntity.badRequest().body(r);
    }

    /**
     * 更新昵称
     * POST /api/v1/wechat/update-nickname { "openid": "xxx", "nickName": "xxx" }
     */
    @PostMapping("/update-nickname")
    public ResponseEntity<Map<String, Object>> updateNickname(@RequestBody Map<String, Object> body) {
        String openid = (String) body.getOrDefault("openid", "");
        String nickName = (String) body.getOrDefault("nickName", "");
        if (openid.isBlank()) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid 不能为空"));
        }
        Map<String, Object> r = miniProgramService.updateNickname(openid, nickName);
        if (Boolean.TRUE.equals(r.get("success"))) {
            return ResponseEntity.ok(r);
        }
        return ResponseEntity.badRequest().body(r);
    }

    /**
     * 发送模板消息
     * POST /api/v1/wechat/send-template
     */
    @PostMapping("/send-template")
    public ResponseEntity<Map<String, Object>> sendTemplate(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String templateId = (String) body.get("templateId");
        @SuppressWarnings("unchecked")
        Map<String, String> data = (Map<String, String>) body.get("data");
        String url = (String) body.get("url");

        if (openid == null || templateId == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/templateId 不能为空"));
        }

        boolean ok = mpService.sendTemplateMessage(storeId, openid, templateId, data, url, null, null);
        return ResponseEntity.ok(Map.of("success", ok));
    }

    /**
     * 发送客服消息
     * POST /api/v1/wechat/send-text
     */
    @PostMapping("/send-text")
    public ResponseEntity<Map<String, Object>> sendText(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String content = (String) body.get("content");

        if (openid == null || content == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/content 不能为空"));
        }

        boolean ok = mpService.sendTextMessage(storeId, openid, content);
        return ResponseEntity.ok(Map.of("success", ok));
    }

    /**
     * 发送订单通知模板消息
     * POST /api/v1/wechat/order-notice
     */
    @PostMapping("/order-notice")
    public ResponseEntity<Map<String, Object>> orderNotice(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String orderNo = (String) body.get("orderNo");
        String productName = (String) body.get("productName");
        String amount = (String) body.get("amount");
        String status = (String) body.get("status");

        if (openid == null || orderNo == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/orderNo 不能为空"));
        }

        boolean ok = mpService.sendOrderNotice(storeId, openid, orderNo,
                productName != null ? productName : "",
                amount != null ? amount : "",
                status != null ? status : "",
                null);
        return ResponseEntity.ok(Map.of("success", ok));
    }

    /**
     * 发送小程序订阅消息
     * POST /api/v1/wechat/subscribe-send
     */
    @PostMapping("/subscribe-send")
    public ResponseEntity<Map<String, Object>> subscribeSend(@RequestBody Map<String, Object> body) {
        Long storeId = body.get("storeId") != null
                ? ((Number) body.get("storeId")).longValue() : 1L;
        String openid = (String) body.get("openid");
        String templateId = (String) body.get("templateId");
        @SuppressWarnings("unchecked")
        Map<String, String> data = (Map<String, String>) body.get("data");
        String page = (String) body.get("page");

        if (openid == null || templateId == null) {
            return ResponseEntity.badRequest().body(Map.of("success", false, "error", "openid/templateId 不能为空"));
        }

        boolean ok = miniProgramService.sendSubscribeMessage(storeId, openid, templateId, data, page);
        return ResponseEntity.ok(Map.of("success", ok));
    }
}
