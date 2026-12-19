package com.lenscabin.api.controller;

import com.lenscabin.api.service.WechatApiClient;
import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.entity.MemberWallet;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.StoreApply;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.FissionMemberRepository;
import com.lenscabin.common.repository.MemberWalletRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.StoreApplyRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.TryonRecordRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import jakarta.servlet.http.HttpServletRequest;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Base64;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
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
    private final TryonRecordRepository tryonRecordRepo;
    private final CouponRecordRepository couponRecordRepo;
    private final CouponRepository couponRepo;
    private final OrderRepository orderRepo;
    private final MemberWalletRepository memberWalletRepo;
    private final FissionMemberRepository fissionMemberRepo;
    private final StoreApplyRepository storeApplyRepo;

    public ApiMemberController(StoreMemberRepository storeMemberRepo,
                               WechatApiClient wechatApiClient,
                               TryonRecordRepository tryonRecordRepo,
                               CouponRecordRepository couponRecordRepo,
                               CouponRepository couponRepo,
                               OrderRepository orderRepo,
                               MemberWalletRepository memberWalletRepo,
                               FissionMemberRepository fissionMemberRepo,
                               StoreApplyRepository storeApplyRepo) {
        this.storeMemberRepo = storeMemberRepo;
        this.wechatApiClient = wechatApiClient;
        this.tryonRecordRepo = tryonRecordRepo;
        this.couponRecordRepo = couponRecordRepo;
        this.couponRepo = couponRepo;
        this.orderRepo = orderRepo;
        this.memberWalletRepo = memberWalletRepo;
        this.fissionMemberRepo = fissionMemberRepo;
        this.storeApplyRepo = storeApplyRepo;
    }

    /**
     * 小程序「我的」页统一统计接口（LC-MP-COUNTER-1117）
     * GET /api/v1/member/stats   （Authorization: Bearer site_...）
     *
     * 一次请求补齐五个原来各处写死/缺失的数字：
     * tryonCount（试戴次数，按 TryonRecord.customerId=user_id 统计）、
     * couponCount（可用券数，AVAILABLE 且未过期）、points（lc_store_member.points，
     * 与积分商城同源）、totalSpent（已支付订单实付合计，替代写死的 ¥5280）、
     * cashBalance / bonusBalance（会员钱包）。
     */
    @GetMapping("/stats")
    public ResponseEntity<Map<String, Object>> stats(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false);
            r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        // 试戴次数：miniapp 试戴记录 customerId = lc_user.id（2026-11-17 起带 token 落库）
        long tryonCount = tryonRecordRepo.countByCustomerId(userId);
        r.put("success", true);
        r.put("userId", userId);
        r.put("tryonCount", tryonCount);

        // 开店资格（2026-12-03）：开店仅对知遇会员开放，「我的」页开店入口按此显隐
        boolean fissionMember = false;
        try {
            fissionMember = fissionMemberRepo.findByUserId(userId)
                    .map(m -> "ACTIVE".equals(m.getStatus())).orElse(false);
        } catch (Exception ignored) {
        }
        r.put("fissionMember", fissionMember);
        String applyStatus = "";
        String storeCode = "";
        try {
            StoreApply apply = storeApplyRepo.findTopByUserIdOrderByCreatedAtDesc(userId).orElse(null);
            if (apply != null) {
                applyStatus = apply.getStatus() != null ? apply.getStatus() : "";
                storeCode = apply.getStoreCode() != null ? apply.getStoreCode() : "";
            }
        } catch (Exception ignored) {
        }
        r.put("storeApplyStatus", applyStatus);
        r.put("storeCode", storeCode);

        // 会员维度（积分/等级/钱包/券）
        List<StoreMember> members = storeMemberRepo.findByUserId(userId);
        if (members.isEmpty()) {
            r.put("memberId", 0);
            r.put("points", 0);
            r.put("memberLevel", "NORMAL");
            r.put("couponCount", 0);
            r.put("totalSpent", BigDecimal.ZERO);
            r.put("cashBalance", BigDecimal.ZERO);
            r.put("bonusBalance", BigDecimal.ZERO);
            return ResponseEntity.ok(r);
        }
        StoreMember member = members.get(0);
        r.put("memberId", member.getId());
        r.put("points", member.getPoints() != null ? member.getPoints() : 0);
        r.put("memberLevel", member.getMemberLevel() != null ? member.getMemberLevel() : "NORMAL");

        // 可用券数（AVAILABLE 且券未过期）
        LocalDateTime now = LocalDateTime.now();
        long couponCount = 0;
        try {
            for (CouponRecord rec : couponRecordRepo.findByMemberIdOrderByClaimedAtDesc(member.getId())) {
                if (!"AVAILABLE".equals(rec.getStatus())) continue;
                Coupon c = rec.getCouponId() != null ? couponRepo.findById(rec.getCouponId()).orElse(null) : null;
                if (c == null || c.getEndTime() == null || c.getEndTime().isAfter(now)) couponCount++;
            }
        } catch (Exception ignored) {
            // 券统计失败不阻塞其余统计
        }
        r.put("couponCount", couponCount);

        // 累计消费：已支付口径（PAID/SHIPPED/DELIVERED/COMPLETED）实付合计
        BigDecimal totalSpent = BigDecimal.ZERO;
        try {
            List<Order> paid = orderRepo.findByUserIdAndStatusIn(userId,
                    Arrays.asList("PAID", "SHIPPED", "DELIVERED", "COMPLETED"));
            for (Order o : paid) {
                if (o.getTotalAmount() != null) totalSpent = totalSpent.add(o.getTotalAmount());
            }
        } catch (Exception ignored) {
        }
        r.put("totalSpent", totalSpent);

        // 钱包
        try {
            MemberWallet wallet = memberWalletRepo.findByMemberIdAndStoreId(member.getId(), member.getStoreId()).orElse(null);
            r.put("cashBalance", wallet != null && wallet.getCashBalance() != null ? wallet.getCashBalance() : BigDecimal.ZERO);
            r.put("bonusBalance", wallet != null && wallet.getBonusBalance() != null ? wallet.getBonusBalance() : BigDecimal.ZERO);
        } catch (Exception ignored) {
            r.put("cashBalance", BigDecimal.ZERO);
            r.put("bonusBalance", BigDecimal.ZERO);
        }
        return ResponseEntity.ok(r);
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