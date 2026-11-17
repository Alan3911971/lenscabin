package com.lenscabin.api.controller;

import com.lenscabin.common.entity.User;
import com.lenscabin.common.repository.UserRepository;
import com.lenscabin.saas.service.ShareInviteRewardService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * C端 - 分享有礼（2026-11-17）
 *
 * <p>业务：分享人转发小程序 → 好友授权登录成功（手机号绑定）→ 分享人自动得 ¥10 无门槛券。
 * 发放由 {@link ShareInviteRewardService} 在登录/授权链路内触发，本控制器只负责
 * 「分享有礼」页的展示数据（奖励明细 + 邀请人数）。</p>
 */
@RestController
@RequestMapping("/api/v1/share")
public class ApiShareController {

    private final ShareInviteRewardService shareRewardService;
    private final UserRepository userRepo;

    public ApiShareController(ShareInviteRewardService shareRewardService,
                              UserRepository userRepo) {
        this.shareRewardService = shareRewardService;
        this.userRepo = userRepo;
    }

    /**
     * 分享有礼页数据
     * GET /api/v1/share/invite/summary?storeId=1
     * 返回：rewardAmount（单张面额）、inviteCount（成功邀请人数）、couponCount（已获券数）、rewards 明细
     */
    @GetMapping("/invite/summary")
    public ResponseEntity<Map<String, Object>> summary(@RequestParam(required = false) Long storeId,
                                                       HttpServletRequest request) {
        Map<String, Object> r = new LinkedHashMap<>();
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) {
            r.put("success", false);
            r.put("error", "未登录或登录已过期");
            return ResponseEntity.status(401).body(r);
        }
        User me = userRepo.findById(userId).orElse(null);
        if (me == null) {
            r.put("success", false);
            r.put("error", "用户不存在");
            return ResponseEntity.badRequest().body(r);
        }
        Map<String, Object> summary = shareRewardService.summary(userId, storeId != null ? storeId : me.getSiteId());
        // 成功邀请人数 = 有奖励记录的人数（幂等表天然就是这个口径）
        summary.put("inviteCount", summary.get("couponCount"));
        return ResponseEntity.ok(summary);
    }
}
