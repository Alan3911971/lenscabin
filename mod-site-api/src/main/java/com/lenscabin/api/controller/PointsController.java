package com.lenscabin.api.controller;

import com.lenscabin.common.entity.PointsLog;
import com.lenscabin.common.entity.StoreMember;
import com.lenscabin.common.util.MemberNames;
import com.lenscabin.common.repository.PointsLogRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.Map;

/**
 * 会员中心 - 我的积分（C 端）
 * <ul>
 *   <li>GET /api/v1/points?memberId=&storeId=   积分余额（lc_store_member.points）</li>
 *   <li>GET /api/v1/points/log?memberId=&page=&size=  积分流水（lc_points_log，分页）</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-17
 */
@RestController
@RequestMapping("/api/v1/points")
public class PointsController {

    private final StoreMemberRepository memberRepo;
    private final PointsLogRepository pointsLogRepo;

    public PointsController(StoreMemberRepository memberRepo, PointsLogRepository pointsLogRepo) {
        this.memberRepo = memberRepo;
        this.pointsLogRepo = pointsLogRepo;
    }

    /** 积分余额 */
    @GetMapping
    public ResponseEntity<Map<String, Object>> balance(@RequestParam Long memberId,
                                                       @RequestParam(required = false) Long storeId) {
        Map<String, Object> r = new HashMap<>();
        var opt = memberRepo.findById(memberId);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("error", "会员不存在");
            return ResponseEntity.ok(r);
        }
        StoreMember m = opt.get();
        r.put("success", true);
        r.put("balance", m.getPoints() != null ? m.getPoints() : 0);
        r.put("memberId", m.getId());
        r.put("memberName", MemberNames.of(m));
        return ResponseEntity.ok(r);
    }

    /** 积分流水（分页） */
    @GetMapping("/log")
    public ResponseEntity<Map<String, Object>> log(@RequestParam Long memberId,
                                                   @RequestParam(defaultValue = "0") int page,
                                                   @RequestParam(defaultValue = "20") int size) {
        Map<String, Object> r = new HashMap<>();
        page = Math.max(0, page);
        size = Math.min(Math.max(1, size), 50);
        Page<PointsLog> p = pointsLogRepo.findByMemberIdOrderByCreatedAtDesc(memberId, PageRequest.of(page, size));
        r.put("success", true);
        r.put("list", p.getContent());
        r.put("currentPage", p.getNumber());
        r.put("totalPages", p.getTotalPages());
        r.put("totalCount", p.getTotalElements());
        return ResponseEntity.ok(r);
    }
}
