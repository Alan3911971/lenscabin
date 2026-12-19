package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatApiClient;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.FissionService;
import com.lenscabin.saas.service.WechatTransferService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.util.*;

/**
 * C端 - 297裂变/知遇会员API
 * <p>279模式：2人回本 · 7人成团 · 9人解锁分红</p>
 */
@RestController
@RequestMapping("/api/v1/fission")
public class ApiFissionController {

    private final FissionService fissionService;
    private final FissionPlanRepository planRepo;
    private final FissionMemberRepository memberRepo;
    private final WechatApiClient wechatApiClient;
    private final UserRepository userRepo;
    private final WechatTransferService wechatTransferService;

    public ApiFissionController(FissionService fissionService,
                                FissionPlanRepository planRepo,
                                FissionMemberRepository memberRepo,
                                WechatApiClient wechatApiClient,
                                UserRepository userRepo,
                                WechatTransferService wechatTransferService) {
        this.fissionService = fissionService;
        this.planRepo = planRepo;
        this.memberRepo = memberRepo;
        this.wechatApiClient = wechatApiClient;
        this.userRepo = userRepo;
        this.wechatTransferService = wechatTransferService;
    }

    /** 活动列表 */
    @GetMapping("/plans")
    public ResponseEntity<Map<String, Object>> plans(@RequestParam(required=false) Long storeId) {
        Map<String, Object> r = new HashMap<>();
        List<FissionPlan> plans = planRepo.findByStoreIdAndStatus(storeId == null ? 1L : storeId, "ACTIVE");
        r.put("success", true); r.put("plans", plans);
        return ResponseEntity.ok(r);
    }

    /** 297入会 */
    @PostMapping("/join")
    public ResponseEntity<Map<String, Object>> join(@RequestBody Map<String, Object> body,
                                                    HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        try {
            Long userId = ApiAuthController.resolveUserId(request);
            if (userId == null) {
                Long uid = body.get("userId") != null ? Long.valueOf(body.get("userId").toString()) : null;
                if (uid == null) {
                    r.put("success", false); r.put("error", "未登录或登录已过期");
                    return ResponseEntity.status(401).body(r);
                }
                userId = uid;
            }
            Long planId = Long.valueOf(body.get("planId").toString());
            Long storeId = body.get("storeId") != null ? Long.valueOf(body.get("storeId").toString()) : 1L;
            String orderNo = body.get("orderNo") != null ? body.get("orderNo").toString() : "";
            Long promoterId = body.get("promoterId") != null ? Long.valueOf(body.get("promoterId").toString()) : null;
            Map<String, Object> result = fissionService.joinMembership(planId, storeId, userId, orderNo, promoterId);
            result.put("success", true);
            return ResponseEntity.ok(result);
        } catch (Exception e) {
            r.put("success", false); r.put("error", e.getMessage());
            return ResponseEntity.ok(r);
        }
    }

    /** 我的知遇会员信息 */
    @GetMapping("/my")
    public ResponseEntity<Map<String, Object>> my(@RequestParam Long planId, HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        FissionMember member = fissionService.getMyMembership(userId, planId);
        if (member == null) {
            r.put("success", false); r.put("error", "您还不是知遇会员");
            return ResponseEntity.ok(r);
        }
        r.put("success", true); r.put("member", member);
        return ResponseEntity.ok(r);
    }

    /** 我的团队 */
    @GetMapping("/teams")
    public ResponseEntity<Map<String, Object>> teams(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        r.put("success", true); r.put("teams", fissionService.getMyTeams(userId));
        return ResponseEntity.ok(r);
    }

    /** 我的奖励明细 */
    @GetMapping("/rewards")
    public ResponseEntity<Map<String, Object>> rewards(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        r.put("success", true); r.put("rewards", fissionService.getMyRewards(userId));
        return ResponseEntity.ok(r);
    }

    /** 我的核销码 */
    @GetMapping("/codes")
    public ResponseEntity<Map<String, Object>> codes(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        r.put("success", true); r.put("codes", fissionService.getMyVerifyCodes(userId));
        return ResponseEntity.ok(r);
    }

    /**
     * 我的试戴推广小程序码（被别人扫）
     * GET /api/v1/fission/promo-qrcode?planId=xxx
     * 扫码落地 pages/scan-tryon/index，scene=pt:{userId}
     */
    @GetMapping("/promo-qrcode")
    public ResponseEntity<Map<String, Object>> promoQrcode(@RequestParam(required = false) Long planId,
                                                           HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        Long targetPlanId = planId;
        if (targetPlanId == null) {
            targetPlanId = planRepo.findFirstByOrderByIdAsc().map(FissionPlan::getId).orElse(null);
        }
        if (targetPlanId == null) {
            r.put("success", false); r.put("error", "暂无活动");
            return ResponseEntity.badRequest().body(r);
        }
        FissionMember member = memberRepo.findByUserIdAndPlanId(userId, targetPlanId).orElse(null);
        if (member == null || !"ACTIVE".equals(member.getStatus())) {
            r.put("success", false); r.put("error", "仅知遇会员可获取推广码");
            return ResponseEntity.badRequest().body(r);
        }
        String scene = "pt:" + userId;
        if (scene.length() > 32) {
            r.put("success", false); r.put("error", "scene 超长");
            return ResponseEntity.badRequest().body(r);
        }
        try {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("scene", scene);
            body.put("page", "pages/scan-tryon/index");
            body.put("check_path", false);
            body.put("env_version", "release");
            body.put("width", 430);
            String bodyJson = new com.fasterxml.jackson.databind.ObjectMapper().writeValueAsString(body);
            byte[] bytes = wechatApiClient.postWithMiniTokenBytes(member.getStoreId(),
                    "/wxa/getwxacodeunlimit", bodyJson);
            if (bytes == null || bytes.length == 0) {
                r.put("success", false); r.put("error", "小程序码生成失败");
                return ResponseEntity.status(502).body(r);
            }
            if (bytes[0] == (byte) '{') {
                String detail = new String(bytes, StandardCharsets.UTF_8);
                r.put("success", false); r.put("error", "小程序码生成失败"); r.put("detail", detail);
                return ResponseEntity.status(502).body(r);
            }
            String base64 = Base64.getEncoder().encodeToString(bytes);
            String mimeType = detectImageMime(bytes);
            r.put("success", true);
            r.put("qrcodeBase64", "data:" + mimeType + ";base64," + base64);
            r.put("scene", scene);
            r.put("page", "pages/scan-tryon/index");
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            r.put("success", false); r.put("error", "生成异常: " + e.getMessage());
            return ResponseEntity.status(500).body(r);
        }
    }

    /**
     * 根据字节头判定真实图片 MIME：微信小程序码 getwxacodeunlimit 实际返回 JPEG/PNG。
     * FF D8 FF → image/jpeg；89 50 4E 47 → image/png；其余按实际默认 JPEG 兜底。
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

    /**
     * 我扫码邀请来的试戴顾客（待转化名单）
     * GET /api/v1/fission/promo-invitees
     */
    @GetMapping("/promo-invitees")
    public ResponseEntity<Map<String, Object>> promoInvitees(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        List<User> invitees = userRepo.findByInviteBy(userId);
        List<Map<String, Object>> items = new ArrayList<>();
        for (User u : invitees) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", u.getId());
            m.put("nickname", u.getNickname() != null ? u.getNickname() : "试戴顾客");
            m.put("avatar", u.getAvatar() != null ? u.getAvatar() : "");
            m.put("phone", u.getPhone() != null ? u.getPhone() : "");
            m.put("createdAt", u.getCreatedAt() != null ? u.getCreatedAt().toString() : "");
            m.put("totalTryonCount", u.getTotalTryonCount());
            items.add(m);
        }
        r.put("success", true);
        r.put("total", items.size());
        r.put("items", items);
        return ResponseEntity.ok(r);
    }

    /** 我的提现记录 */
    @GetMapping("/withdraws")
    public ResponseEntity<Map<String, Object>> withdraws(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        r.put("success", true); r.put("withdraws", fissionService.getMyWithdraws(userId));
        return ResponseEntity.ok(r);
    }

    /** 申请提现 */
    @PostMapping("/withdraw")
    public ResponseEntity<Map<String, Object>> withdraw(@RequestBody Map<String, Object> body,
                                                        HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        try {
            Long userId = ApiAuthController.resolveUserId(request);
            if (userId == null) {
                r.put("success", false); r.put("error", "未登录或登录已过期");
                return ResponseEntity.status(401).body(r);
            }
            Long planId = Long.valueOf(body.get("planId").toString());
            Long storeId = body.get("storeId") != null ? Long.valueOf(body.get("storeId").toString()) : 1L;
            BigDecimal amount = new BigDecimal(body.get("amount").toString());
            String payMethod = body.get("payMethod") != null ? body.get("payMethod").toString() : "WECHAT";
            String payAccount = body.get("payAccount") != null ? body.get("payAccount").toString() : "";
            // 收款人真实姓名：金额 ≥2000 元时微信必填（<2000 可选）
            String realName = body.get("realName") != null ? body.get("realName").toString().trim() : "";
            FissionWithdraw w = fissionService.applyWithdraw(userId, storeId, planId, amount, payMethod, payAccount, realName);
            r.put("success", true);
            r.put("withdrawId", w.getId());
            r.put("status", w.getStatus());
            // WAIT_USER_CONFIRM：需前端拉起「用户确认收款」页
            r.put("needConfirm", "WAIT_USER_CONFIRM".equals(w.getStatus()));
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            r.put("success", false); r.put("error", e.getMessage());
            return ResponseEntity.ok(r);
        }
    }

    /**
     * 用户确认收款：下发拉起微信确认页所需参数
     * GET /api/v1/fission/withdraw/{id}/confirm-info
     * 返回 packageInfo / mchId / appId，前端调 wx.requestMerchantTransfer
     */
    @GetMapping("/withdraw/{id}/confirm-info")
    public ResponseEntity<Map<String, Object>> withdrawConfirmInfo(@PathVariable Long id, HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false); r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        FissionWithdraw w = fissionService.getWithdrawById(id);
        if (w == null) {
            r.put("success", false); r.put("error", "提现记录不存在");
            return ResponseEntity.ok(r);
        }
        if (!w.getUserId().equals(userId)) {
            r.put("success", false); r.put("error", "无权操作该提现记录");
            return ResponseEntity.status(403).body(r);
        }
        if (!"WAIT_USER_CONFIRM".equals(w.getStatus())) {
            r.put("success", false);
            r.put("error", "当前状态(" + w.getStatus() + ")无需确认收款");
            return ResponseEntity.ok(r);
        }
        r.put("success", true);
        r.put("withdrawId", w.getId());
        r.put("packageInfo", w.getPackageInfo());
        r.put("mchId", wechatTransferService.getMchId());
        r.put("appId", wechatTransferService.getAppId());
        return ResponseEntity.ok(r);
    }
}
