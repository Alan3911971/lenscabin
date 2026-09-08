package com.lenscabin.api.controller;

import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.StoreRepair;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.StoreRepairRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * 会员中心 - 售后服务（C 端）
 * <ul>
 *   <li>GET  /api/v1/aftersale/list?phone=&storeId=  我的售后（维修 + 退款/退换，按手机号）</li>
 *   <li>POST /api/v1/aftersale/create  申请售后（type=repair|refund）</li>
 * </ul>
 *
 * @author reasonix
 * @since 2026-08-17
 */
@RestController
@RequestMapping({"/api/v1/aftersale", "/api/v1/aftersales"}) // 单复数兼容(BUG-MC-ROUTE-001)
public class AftersaleController {

    private final StoreRepairRepository repairRepo;
    private final StoreRefundRepository refundRepo;

    public AftersaleController(StoreRepairRepository repairRepo, StoreRefundRepository refundRepo) {
        this.repairRepo = repairRepo;
        this.refundRepo = refundRepo;
    }

    /** 我的售后列表（按手机号）：{repairs:[...], refunds:[...]} */
    @GetMapping("/list")
    public ResponseEntity<Map<String, Object>> list(@RequestParam String phone,
                                                    @RequestParam(required = false) Long storeId) {
        Map<String, Object> r = new HashMap<>();
        List<StoreRepair> repairs = repairRepo.findByCustomerPhoneOrderByCreatedAtDesc(phone);
        List<StoreRefund> refunds = refundRepo.findByCustomerPhoneOrderByCreatedAtDesc(phone);
        r.put("success", true);
        r.put("repairs", repairs);
        r.put("refunds", refunds);
        r.put("count", repairs.size() + refunds.size());
        return ResponseEntity.ok(r);
    }

    /**
     * 申请售后
     * 请求: {"type":"repair|refund", "storeId":1, "orderId":123, "problemDesc":"镜腿松动",
     *        "customerName":"张三", "customerPhone":"13800001234"}
     * repair 额外: repairType(FRAME_ADJUST/LENS_REPLACE/NOSE_PAD/SCREW/CLEANING/OTHER)
     * refund 额外: refundType(RETURN/EXCHANGE), reason, refundAmount
     */
    @PostMapping("/create")
    public ResponseEntity<Map<String, Object>> create(@RequestBody Map<String, String> body) {
        Map<String, Object> r = new HashMap<>();
        String type = body.get("type");
        String customerName = body.get("customerName");
        String customerPhone = body.get("customerPhone");
        if (type == null || customerPhone == null || customerPhone.isBlank()) {
            r.put("success", false);
            r.put("error", "参数错误：type/customerPhone 必填");
            return ResponseEntity.badRequest().body(r);
        }
        Long storeId = parseLong(body.get("storeId"));
        Long orderId = parseLong(body.get("orderId"));
        if (storeId == null) {
            r.put("success", false);
            r.put("error", "参数错误：storeId 必填");
            return ResponseEntity.badRequest().body(r);
        }

        if ("repair".equalsIgnoreCase(type)) {
            StoreRepair repair = new StoreRepair();
            repair.setStoreId(storeId);
            repair.setOrderId(orderId);
            repair.setRepairType(body.get("repairType") != null ? body.get("repairType") : "OTHER");
            repair.setProblemDesc(body.get("problemDesc"));
            repair.setCustomerName(customerName);
            repair.setCustomerPhone(customerPhone);
            repair.setStatus("RECEIVED");
            repairRepo.save(repair);
            r.put("success", true);
            r.put("id", repair.getId());
            r.put("status", "RECEIVED");
            r.put("message", "维修申请已提交");
            return ResponseEntity.ok(r);
        }

        if ("refund".equalsIgnoreCase(type)) {
            StoreRefund refund = new StoreRefund();
            refund.setStoreId(storeId);
            refund.setOrderId(orderId);
            refund.setRefundType(body.get("refundType") != null ? body.get("refundType") : "RETURN");
            refund.setReason(body.get("reason"));
            if (body.get("refundAmount") != null && !body.get("refundAmount").isBlank()) {
                try {
                    refund.setRefundAmount(new java.math.BigDecimal(body.get("refundAmount").trim()));
                } catch (Exception ignored) {
                    // 金额格式错误则留空，由门店审核确定
                }
            }
            refund.setCustomerName(customerName);
            refund.setCustomerPhone(customerPhone);
            refund.setStatus("SUBMITTED");
            refundRepo.save(refund);
            r.put("success", true);
            r.put("id", refund.getId());
            r.put("status", "SUBMITTED");
            r.put("message", "退款/退换申请已提交");
            return ResponseEntity.ok(r);
        }

        r.put("success", false);
        r.put("error", "type 仅支持 repair/refund");
        return ResponseEntity.badRequest().body(r);
    }

    private static Long parseLong(String s) {
        if (s == null || s.isBlank()) return null;
        try {
            return Long.valueOf(s.trim());
        } catch (Exception e) {
            return null;
        }
    }
}
