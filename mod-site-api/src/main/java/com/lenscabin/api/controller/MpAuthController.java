package com.lenscabin.api.controller;

import com.lenscabin.api.service.SiteTokenService;
import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.saas.service.WxMpLoginService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 公众号验证码登录（2026-11-09 起替代短信验证码）。
 *
 * <p>三条接口：</p>
 * <ul>
 *   <li>{@code POST /api/v1/auth/mp/send} — 请求验证码；已关注直接推，未关注返回二维码</li>
 *   <li>{@code POST /api/v1/auth/mp/login} — 校验码并签发 token</li>
 *   <li>{@code GET  /api/v1/auth/mp/poll} — 扫码后轮询，告诉前端可以切到输码了</li>
 *   <li>{@code GET  /api/v1/auth/mp/qrcode} — 门店公众号的永久关注二维码（登录页常驻展示）</li>
 * </ul>
 *
 * <p>参数里 {@code storeId} 可以不传：不传就按手机号在 lc_user 的归属门店兜底。
 * 因为公众号是门店自己的，必须先确定门店才能发码。</p>
 */
@RestController
@RequestMapping("/api/v1/auth/mp")
public class MpAuthController {

    private final WxMpLoginService mpLoginService;
    private final UserRepository userRepository;
    private final SiteTokenService siteTokenService;

    public MpAuthController(WxMpLoginService mpLoginService,
                            UserRepository userRepository,
                            SiteTokenService siteTokenService) {
        this.mpLoginService = mpLoginService;
        this.userRepository = userRepository;
        this.siteTokenService = siteTokenService;
    }

    /** 请求验证码 */
    @PostMapping("/send")
    public Map<String, Object> send(@RequestBody Map<String, Object> body, HttpServletRequest req) {
        String phone = txt(body.get("phone"));
        Long storeId = num(body.get("storeId"));
        return mpLoginService.send(storeId, phone, clientIp(req));
    }

    /** 校验验证码并登录，返回结构与 /auth/sms/login 一致，前端可以少改 */
    @PostMapping("/login")
    public Map<String, Object> login(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new LinkedHashMap<>();
        String phone = txt(body.get("phone"));
        String code = txt(body.get("code"));
        Long storeId = num(body.get("storeId"));

        Map<String, Object> v = mpLoginService.verify(storeId, phone, code);
        if (!Boolean.TRUE.equals(v.get("success"))) {
            return v;
        }
        Long userId = ((Number) v.get("userId")).longValue();
        User user = userRepository.findById(userId).orElse(null);
        if (user == null) {
            r.put("success", false);
            r.put("message", "账号不存在");
            return r;
        }

        Map<String, Object> userInfo = new LinkedHashMap<>();
        userInfo.put("id", user.getId());
        userInfo.put("nickname", user.getNickname() != null ? user.getNickname() : "用户");
        userInfo.put("avatar", user.getAvatar() != null ? user.getAvatar() : "");
        userInfo.put("phone", user.getPhone() != null ? user.getPhone() : "");
        userInfo.put("memberLevel", user.getMemberLevel());
        userInfo.put("points", user.getPoints());
        userInfo.put("role", user.getRole());
        userInfo.put("loginTime", System.currentTimeMillis());

        r.put("success", true);
        r.put("message", "登录成功");
        r.put("userToken", UUID.randomUUID().toString().replace("-", ""));
        r.put("userInfo", userInfo);
        try {
            r.put("token", siteTokenService.issue(user.getId()));
        } catch (Exception e) {
            // 签发失败不阻断登录，与 PhoneAuthController 的处理保持一致（2026-11-09：不能再空吞，必须留痕）
            org.slf4j.LoggerFactory.getLogger(MpAuthController.class)
                    .error("签发 token 失败 userId={}", userId, e);
        }
        return r;
    }

    /** 扫码关注后轮询：status=SENT 表示码已推到公众号，前端切到输码界面 */
    @GetMapping("/poll")
    public Map<String, Object> poll(@RequestParam(required = false) String phone,
                                    @RequestParam(required = false) String scene,
                                    @RequestParam(required = false) Long storeId) {
        return mpLoginService.poll(storeId, phone, scene);
    }

    /**
     * 门店公众号的关注二维码（登录页常驻展示用）。
     *
     * <p>不带手机号，只做「引导关注」：用户先扫码关注，再回页面输手机号获取验证码。
     * 二维码是永久码，不会像 {@code /send} 返回的临时码那样 10 分钟失效。</p>
     */
    @GetMapping("/qrcode")
    public Map<String, Object> qrcode(@RequestParam(required = false) Long storeId) {
        return mpLoginService.subscribeQrcode(storeId);
    }

    private static String txt(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static Long num(Object o) {
        if (o == null || String.valueOf(o).isBlank()) return null;
        try {
            return Long.valueOf(String.valueOf(o).trim());
        } catch (Exception e) {
            return null;
        }
    }

    private static String clientIp(HttpServletRequest req) {
        if (req == null) return null;
        String[] heads = {"X-Forwarded-For", "X-Real-IP"};
        for (String h : heads) {
            String v = req.getHeader(h);
            if (v != null && !v.isBlank()) return v.split(",")[0].trim();
        }
        return req.getRemoteAddr();
    }
}
