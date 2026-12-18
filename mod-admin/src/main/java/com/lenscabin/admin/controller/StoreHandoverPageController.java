package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.StoreHandover;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.StoreCashDeskService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 门店交接班：页面 + 数据接口。
 * 页面 /admin/store/handover（/handover-new 为同页别名），接口 /admin/store/service/handover/*。
 * 旧的表单版交接班（/admin/store/service/shift、shift-list.html）已删除。
 * 所有数字来自本店配镜订单与退款单的实时汇总，交班时固化为交接单。
 */
@Controller
@RequestMapping("/admin/store")
public class StoreHandoverPageController {

    private final StoreCashDeskService cashDesk;

    public StoreHandoverPageController(StoreCashDeskService cashDesk) {
        this.cashDesk = cashDesk;
    }

    @GetMapping({"/handover", "/handover-new"})
    public String page(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        SessionUser me = SessionUtils.currentUser();
        model.addAttribute("me", me);
        model.addAttribute("boundStore", storeId != null);
        if (storeId != null) {
            LocalDateTime start = cashDesk.currentShiftStart(storeId);
            model.addAttribute("shiftStart", StoreCashDeskService.fmt(start));
            StoreCashDeskService.Summary preview = cashDesk.summarize(storeId, start, LocalDateTime.now());
            model.addAttribute("preview", preview);
            boolean netNegative = preview.getNetRevenue() != null && preview.getNetRevenue().signum() < 0;
            model.addAttribute("previewStats", ListStats.of(
                    ListStats.stat("已支付配镜单", preview.getOrderCount() + " 单", "accent"),
                    ListStats.stat("实收合计", "¥" + money(preview.getActualReceived()), "ok"),
                    ListStats.stat("退款", "¥" + money(preview.getRefundAmount()), "danger"),
                    ListStats.stat("净收", (netNegative ? "-¥" : "¥") + money(netNegative ? preview.getNetRevenue().abs() : preview.getNetRevenue()))
            ));
            model.addAttribute("openHandover", cashDesk.openHandover(storeId));
            java.util.List<StoreHandover> handovers = cashDesk.listHandovers(storeId);
            model.addAttribute("handovers", handovers);
            long statOpen = handovers.stream().filter(h -> "OPEN".equals(h.getStatus())).count();
            long statConfirmed = handovers.stream().filter(h -> "CONFIRMED".equals(h.getStatus())).count();
            long statRejected = handovers.stream().filter(h -> "REJECTED".equals(h.getStatus())).count();
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("交接单总数", handovers.size()),
                    ListStats.stat("待接班确认", statOpen, "warn"),
                    ListStats.stat("已接班", statConfirmed, "ok"),
                    ListStats.stat("已驳回", statRejected, "danger")
            ));
        }
        return "admin/store/handover";
    }

    // ───────────────────────── 接口 ─────────────────────────

    /** 当班实时汇总 */
    @ResponseBody
    @GetMapping("/service/handover/preview")
    public ResponseEntity<Map<String, Object>> preview() {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        LocalDateTime start = cashDesk.currentShiftStart(storeId);
        Map<String, Object> out = json(cashDesk.summarize(storeId, start, LocalDateTime.now()));
        StoreHandover open = cashDesk.openHandover(storeId);
        out.put("openHandover", open != null ? json(open) : null);
        return ResponseEntity.ok(out);
    }

    @ResponseBody
    @PostMapping("/service/handover/submit")
    public ResponseEntity<Map<String, Object>> submit(@RequestBody(required = false) Map<String, Object> body) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        try {
            StoreHandover h = cashDesk.submitHandover(storeId, SessionUtils.currentUser(), str(body, "handoverNote"));
            return ResponseEntity.ok(Map.of("success", true, "message", "交班成功，等待接班人确认", "handover", json(h)));
        } catch (IllegalStateException e) {
            return err(HttpStatus.CONFLICT, e.getMessage());
        } catch (IllegalArgumentException e) {
            return err(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @ResponseBody
    @PostMapping("/service/handover/confirm/{id}")
    public ResponseEntity<Map<String, Object>> confirm(@PathVariable Long id,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        BigDecimal cash = decimal(body, "cashCounted");
        if (cash == null) return err(HttpStatus.BAD_REQUEST, "请填写清点现金");
        try {
            StoreHandover h = cashDesk.confirmHandover(storeId, id, SessionUtils.currentUser(), cash);
            return ResponseEntity.ok(Map.of("success", true, "message", "接班确认成功", "handover", json(h)));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return err(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @ResponseBody
    @PostMapping("/service/handover/reject/{id}")
    public ResponseEntity<Map<String, Object>> reject(@PathVariable Long id,
                                                      @RequestBody(required = false) Map<String, Object> body) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        try {
            StoreHandover h = cashDesk.rejectHandover(storeId, id, SessionUtils.currentUser(), str(body, "rejectReason"));
            return ResponseEntity.ok(Map.of("success", true, "message", "已驳回，需交班人重新交班", "handover", json(h)));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return err(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    @ResponseBody
    @GetMapping("/service/handover/detail/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable Long id) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        StoreHandover h = cashDesk.getHandover(storeId, id);
        if (h == null) return err(HttpStatus.NOT_FOUND, "交接单不存在或不属于当前门店");
        Map<String, Object> out = json(h);
        StoreCashDeskService.Summary s = cashDesk.summarize(storeId, h.getShiftStart(), h.getShiftEnd());
        out.put("orders", s.getOrders());
        out.put("refunds", s.getRefunds());
        return ResponseEntity.ok(out);
    }

    // ───────────────────────── 工具 ─────────────────────────

    private static String money(BigDecimal v) {
        return new java.text.DecimalFormat("#,##0.00").format(v == null ? BigDecimal.ZERO : v);
    }

    static Map<String, Object> json(StoreHandover h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.getId());
        m.put("handoverNo", h.getHandoverNo());
        m.put("storeId", h.getStoreId());
        m.put("handoverStaffId", h.getHandoverStaffId());
        m.put("handoverStaffName", h.getHandoverStaffName());
        m.put("takeoverStaffId", h.getTakeoverStaffId());
        m.put("takeoverStaffName", h.getTakeoverStaffName());
        m.put("shiftStart", StoreCashDeskService.fmt(h.getShiftStart()));
        m.put("shiftEnd", StoreCashDeskService.fmt(h.getShiftEnd()));
        m.put("orderCount", nz(h.getOrderCount()));
        m.put("totalRevenue", h.getTotalRevenue());
        m.put("cashAmount", h.getCashAmount());
        m.put("wechatAmount", h.getWechatAmount());
        m.put("alipayAmount", h.getAlipayAmount());
        m.put("otherAmount", h.getOtherAmount());
        m.put("refundCount", nz(h.getRefundCount()));
        m.put("refundAmount", h.getRefundAmount());
        m.put("netRevenue", h.getNetRevenue());
        m.put("prescriptionCount", nz(h.getPrescriptionCount()));
        m.put("frameCount", nz(h.getFrameCount()));
        m.put("lensCount", nz(h.getLensCount()));
        m.put("newMemberCount", nz(h.getNewMemberCount()));
        m.put("cashCounted", h.getCashCounted());
        m.put("cashDifference", h.getCashDifference());
        m.put("selfConfirmed", nz(h.getSelfConfirmed()) == 1);
        m.put("status", h.getStatus());
        m.put("statusName", StoreCashDeskService.statusName(h.getStatus()));
        m.put("handoverNote", h.getHandoverNote());
        m.put("rejectReason", h.getRejectReason());
        m.put("createdAt", StoreCashDeskService.fmt(h.getCreatedAt()));
        m.put("confirmedAt", StoreCashDeskService.fmt(h.getConfirmedAt()));
        return m;
    }

    static Map<String, Object> json(StoreCashDeskService.Summary s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("shiftStart", StoreCashDeskService.fmt(s.getStart()));
        m.put("shiftEnd", StoreCashDeskService.fmt(s.getEnd()));
        m.put("orderCount", s.getOrderCount());
        m.put("totalAmount", s.getTotalAmount());
        m.put("totalRevenue", s.getActualReceived());
        m.put("actualReceived", s.getActualReceived());
        m.put("cashAmount", s.getCashAmount());
        m.put("wechatAmount", s.getWechatAmount());
        m.put("alipayAmount", s.getAlipayAmount());
        m.put("otherAmount", s.getOtherAmount());
        m.put("refundCount", s.getRefundCount());
        m.put("refundAmount", s.getRefundAmount());
        m.put("netRevenue", s.getNetRevenue());
        m.put("prescriptionCount", s.getPrescriptionCount());
        m.put("frameCount", s.getFrameCount());
        m.put("lensCount", s.getLensCount());
        m.put("newMemberCount", s.getNewMemberCount());
        m.put("orders", s.getOrders());
        m.put("refunds", s.getRefunds());
        return m;
    }

    static ResponseEntity<Map<String, Object>> err(HttpStatus status, String message) {
        return ResponseEntity.status(status).body(Map.of("success", false, "message", message));
    }

    static String role() {
        SessionUser u = SessionUtils.currentUser();
        return u != null && u.getRole() != null ? u.getRole() : "";
    }

    static String str(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        return body.get(key).toString();
    }

    static BigDecimal decimal(Map<String, Object> body, String key) {
        if (body == null || body.get(key) == null) return null;
        try {
            return new BigDecimal(body.get(key).toString().trim());
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static int nz(Integer v) {
        return v != null ? v : 0;
    }

}
