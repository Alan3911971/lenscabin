package com.lenscabin.api.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.FissionService;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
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

    public ApiFissionController(FissionService fissionService, FissionPlanRepository planRepo) {
        this.fissionService = fissionService;
        this.planRepo = planRepo;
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
            FissionWithdraw w = fissionService.applyWithdraw(userId, storeId, planId, amount, payMethod, payAccount);
            r.put("success", true); r.put("withdrawId", w.getId()); r.put("status", w.getStatus());
            return ResponseEntity.ok(r);
        } catch (Exception e) {
            r.put("success", false); r.put("error", e.getMessage());
            return ResponseEntity.ok(r);
        }
    }
}
