package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Prescription;
import com.lenscabin.common.repository.PrescriptionRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员中心 - 我的验光处置单（C 端）
 * <ul>
 *   <li>GET /api/v1/prescription/list?memberId=    我的验光处置单列表（新→旧）</li>
 *   <li>GET /api/v1/prescription/{id}?memberId=    验光处置单详情（校验归属）</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-17
 */
@RestController
@RequestMapping("/api/v1/prescription")
public class PrescriptionController {

    private final PrescriptionRepository prescriptionRepo;

    public PrescriptionController(PrescriptionRepository prescriptionRepo) {
        this.prescriptionRepo = prescriptionRepo;
    }

    /** 我的验光处置单列表 */
    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long memberId) {
        Map<String, Object> r = new HashMap<>();
        List<Prescription> list = prescriptionRepo.findByMemberIdOrderByCreatedAtDesc(memberId);
        r.put("success", true);
        r.put("count", list.size());
        r.put("list", list);
        return ResponseEntity.ok(r);
    }

    /** 验光处置单详情（校验 memberId 归属，防越权） */
    @GetMapping("/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable Long id, @RequestParam Long memberId) {
        Map<String, Object> r = new HashMap<>();
        var opt = prescriptionRepo.findById(id);
        if (opt.isEmpty()) {
            r.put("success", false);
            r.put("error", "验光处置单不存在");
            return ResponseEntity.ok(r);
        }
        Prescription p = opt.get();
        if (p.getMemberId() == null || !p.getMemberId().equals(memberId)) {
            r.put("success", false);
            r.put("error", "无权查看该验光处置单");
            return ResponseEntity.ok(r);
        }
        r.put("success", true);
        r.put("prescription", p);
        return ResponseEntity.ok(r);
    }
}
