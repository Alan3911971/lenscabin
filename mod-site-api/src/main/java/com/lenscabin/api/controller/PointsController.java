package com.lenscabin.api.controller;

import com.lenscabin.common.entity.PointsLog;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.PointsLogRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import jakarta.servlet.http.HttpServletRequest;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * 会员中心 - 我的积分（C 端）
 * <ul>
 *   <li>GET /api/v1/points?memberId=&storeId=   积分余额（lc_store_member.points）</li>
 *   <li>GET /api/v1/points/log?memberId=&page=&size=  积分流水（lc_points_log，分页）</li>
 *   <li>2026-11-17（LC-MP-COUNTER-1117）：memberId 可省略改带 Authorization token；
 *       新增 POST /sign（每日签到，原子 +5，当日幂等）与 POST /exchange（积分兑换，带余额守卫原子扣减），
 *       替换积分商城页原来的本地假积分（storage 580 + 假签到/假兑换）。</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-17
 */
@RestController
@RequestMapping("/api/v1/points")
public class PointsController {

    /** 每日签到固定加分（与原前端 mock 口径一致） */
    static final int SIGN_REWARD = 5;

    private final StoreMemberRepository memberRepo;
    private final PointsLogRepository pointsLogRepo;

    public PointsController(StoreMemberRepository memberRepo, PointsLogRepository pointsLogRepo) {
        this.memberRepo = memberRepo;
        this.pointsLogRepo = pointsLogRepo;
    }

    /** 从 token（优先）或 memberId 参数解析会员 */
    private StoreMember resolveMember(Long memberId, HttpServletRequest request) {
        if (memberId != null) {
            return memberRepo.findById(memberId).orElse(null);
        }
        Long userId = ApiAuthController.resolveUserId(request);
        if (userId == null) return null;
        var members = memberRepo.findByUserId(userId);
        return members.isEmpty() ? null : members.get(0);
    }

    /** 积分余额 */
    @GetMapping
    public ResponseEntity<Map<String, Object>> balance(@RequestParam(required = false) Long memberId,
                                                       @RequestParam(required = false) Long storeId,
                                                       HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        StoreMember m = resolveMember(memberId, request);
        if (m == null) {
            r.put("success", false);
            r.put("error", "会员不存在或未登录");
            return ResponseEntity.status(memberId == null ? 401 : 404).body(r);
        }
        r.put("success", true);
        r.put("balance", m.getPoints() != null ? m.getPoints() : 0);
        r.put("memberId", m.getId());
        r.put("memberName", MemberNames.of(m));
        return ResponseEntity.ok(r);
    }

    /** 积分流水（分页） */
    @GetMapping("/log")
    public ResponseEntity<Map<String, Object>> log(@RequestParam(required = false) Long memberId,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size,
                                                   HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        StoreMember m = resolveMember(memberId, request);
        if (m == null) {
            r.put("success", false);
            r.put("error", "会员不存在或未登录");
            return ResponseEntity.status(memberId == null ? 401 : 404).body(r);
        }
        page = Math.max(0, page);
        size = Math.min(Math.max(1, size), 50);
        Page<PointsLog> p = pointsLogRepo.findByMemberIdOrderByCreatedAtDesc(m.getId(), PageRequest.of(page, size));
        r.put("success", true);
        r.put("list", p.getContent());
        r.put("currentPage", p.getNumber());
        r.put("totalPages", p.getTotalPages());
        r.put("totalCount", p.getTotalElements());
        return ResponseEntity.ok(r);
    }

    /**
     * 每日签到：POST /api/v1/points/sign（Authorization）
     * 当日已签（存在当天 00:00 之后的 SIGN_IN 流水）直接幂等返回；
     * 加分走 StoreMemberRepository.adjustPoints 原子 UPDATE，落 PointsLog 流水。
     */
    @PostMapping("/sign")
    @Transactional
    public ResponseEntity<Map<String, Object>> sign(HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        StoreMember m = resolveMember(null, request);
        if (m == null) {
            r.put("success", false);
            r.put("error", "请先登录");
            return ResponseEntity.status(401).body(r);
        }
        LocalDateTime todayStart = LocalDate.now().atStartOfDay();
        if (!pointsLogRepo.findByMemberIdAndChangeTypeAndCreatedAtAfter(m.getId(), "SIGN_IN", todayStart).isEmpty()) {
            r.put("success", false);
            r.put("error", "今日已签到");
            r.put("alreadySigned", true);
            r.put("balance", m.getPoints() != null ? m.getPoints() : 0);
            return ResponseEntity.ok(r);
        }
        memberRepo.adjustPoints(m.getId(), SIGN_REWARD);
        int balanceAfter = readBalance(m.getId());
        saveLog(m, "SIGN_IN", SIGN_REWARD, balanceAfter, "DAILY_SIGN", null, "每日签到");
        r.put("success", true);
        r.put("reward", SIGN_REWARD);
        r.put("balance", balanceAfter);
        return ResponseEntity.ok(r);
    }

    /**
     * 积分兑换：POST /api/v1/points/exchange（Authorization）
     * body: { goodsId, goodsName, points }
     * 扣分走 adjustPointsGuarded（points >= cost 才扣，影响 0 行 = 余额不足拒绝，不许负积分）。
     */
    @PostMapping("/exchange")
    @Transactional
    public ResponseEntity<Map<String, Object>> exchange(@RequestBody Map<String, Object> body, HttpServletRequest request) {
        Map<String, Object> r = new HashMap<>();
        StoreMember m = resolveMember(null, request);
        if (m == null) {
            r.put("success", false);
            r.put("error", "请先登录");
            return ResponseEntity.status(401).body(r);
        }
        int cost;
        try {
            cost = Integer.parseInt(String.valueOf(body.get("points")).trim());
        } catch (Exception e) {
            r.put("success", false);
            r.put("error", "积分参数不合法");
            return ResponseEntity.badRequest().body(r);
        }
        if (cost <= 0 || cost > 1_000_000) {
            r.put("success", false);
            r.put("error", "积分参数不合法");
            return ResponseEntity.badRequest().body(r);
        }
        String goodsName = body.get("goodsName") != null ? String.valueOf(body.get("goodsName")) : "积分兑换";
        Long goodsId = null;
        try { goodsId = body.get("goodsId") != null ? Long.parseLong(String.valueOf(body.get("goodsId")).trim()) : null; } catch (Exception ignored) {}

        int affected = memberRepo.adjustPointsGuarded(m.getId(), cost);
        if (affected == 0) {
            r.put("success", false);
            r.put("error", "积分不足");
            r.put("balance", readBalance(m.getId()));
            return ResponseEntity.ok(r);
        }
        int balanceAfter = readBalance(m.getId());
        saveLog(m, "EXCHANGE", -cost, balanceAfter, "POINTS_GOODS", goodsId, goodsName);
        r.put("success", true);
        r.put("balance", balanceAfter);
        r.put("goodsName", goodsName);
        return ResponseEntity.ok(r);
    }

    /** 原子 UPDATE 后重读真实余额（adjustPoints 不回填实体） */
    private int readBalance(Long memberId) {
        return memberRepo.findById(memberId).map(m -> m.getPoints() != null ? m.getPoints() : 0).orElse(0);
    }

    private void saveLog(StoreMember m, String changeType, int amount, int balanceAfter, String bizType, Long bizId, String remark) {
        try {
            PointsLog log = new PointsLog();
            log.setMemberId(m.getId());
            log.setStoreId(m.getStoreId());
            log.setChangeType(changeType);
            log.setChangeAmount(amount);
            log.setBalanceAfter(balanceAfter);
            log.setBizType(bizType);
            log.setBizId(bizId);
            log.setRemark(remark);
            pointsLogRepo.save(log);
        } catch (Exception ignored) {
            // 流水落库失败不回滚主账（主账已是原子 UPDATE 的事实）
        }
    }
}
