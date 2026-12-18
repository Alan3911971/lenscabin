package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.StoreDailySettlement;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.StoreCashDeskService;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import static com.lenscabin.admin.controller.StoreHandoverPageController.*;

/**
 * 门店日结：页面 + 数据接口。
 * 页面 /admin/store/settlement（/settlement-new 为同页别名），接口 /admin/store/service/settlement/*。
 * 某日汇总由本店配镜订单与退款单实时计算；「生成日结单」把当日汇总存为草稿，店长确认后锁定。
 */
@Controller
@RequestMapping("/admin/store")
public class StoreSettlementPageController {

    private static final Set<String> ROLES_MANAGER = Set.of(
            "SAAS_ADMIN", "ADMIN", "FACTORY_ADMIN", "STORE_MANAGER", "MANAGER", "STORE_ADMIN");

    private final StoreCashDeskService cashDesk;

    public StoreSettlementPageController(StoreCashDeskService cashDesk) {
        this.cashDesk = cashDesk;
    }

    @GetMapping({"/settlement", "/settlement-new"})
    public String page(@RequestParam(required = false) String date, Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        SessionUser me = SessionUtils.currentUser();
        model.addAttribute("me", me);
        model.addAttribute("boundStore", storeId != null);
        model.addAttribute("canLock", me != null && me.getRole() != null && ROLES_MANAGER.contains(me.getRole()));
        if (storeId != null) {
            LocalDate d;
            try {
                d = date != null && !date.isBlank() ? LocalDate.parse(date.trim()) : LocalDate.now().minusDays(1);
            } catch (DateTimeParseException e) {
                d = LocalDate.now().minusDays(1);
            }
            model.addAttribute("previewDate", d.toString());
            model.addAttribute("preview", StoreHandoverPageController.json(
                    cashDesk.summarize(storeId, d.atStartOfDay(), d.plusDays(1).atStartOfDay())));
            model.addAttribute("previewSettlement", cashDesk.findSettlement(storeId, d));
            List<StoreDailySettlement> settlements = cashDesk.listSettlements(storeId);
            model.addAttribute("settlements", settlements);
            // 列表页标准块指标：本店全部日结单（全量口径，与所选结算日期无关）
            long lockedCount = settlements.stream()
                    .filter(s -> StoreDailySettlement.STATUS_LOCKED.equals(s.getStatus())).count();
            BigDecimal netSum = settlements.stream()
                    .map(s -> s.getNetRevenue() == null ? BigDecimal.ZERO : s.getNetRevenue())
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            model.addAttribute("stats", ListStats.of(
                    ListStats.stat("日结单总数", settlements.size(), "accent"),
                    ListStats.stat("已锁定", lockedCount, "ok"),
                    ListStats.stat("草稿", settlements.size() - lockedCount, "warn"),
                    ListStats.stat("累计净收", String.format("¥%,.2f", netSum))));
        }
        return "admin/store/settlement";
    }

    // ───────────────────────── 接口 ─────────────────────────

    /** 某日实时汇总 + 该日日结单状态 */
    @ResponseBody
    @GetMapping("/service/settlement/preview")
    public ResponseEntity<Map<String, Object>> preview(@RequestParam String date) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        LocalDate d = parse(date);
        if (d == null) return err(HttpStatus.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
        Map<String, Object> out = StoreHandoverPageController.json(
                cashDesk.summarize(storeId, d.atStartOfDay(), d.plusDays(1).atStartOfDay()));
        out.put("settleDate", d.toString());
        StoreDailySettlement s = cashDesk.findSettlement(storeId, d);
        out.put("settlement", s != null ? json(s) : null);
        return ResponseEntity.ok(out);
    }

    @ResponseBody
    @PostMapping("/service/settlement/generate")
    public ResponseEntity<Map<String, Object>> generate(@RequestParam String date) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        if (!ROLES_MANAGER.contains(role())) return err(HttpStatus.FORBIDDEN, "仅店长可生成日结单");
        LocalDate d = parse(date);
        if (d == null) return err(HttpStatus.BAD_REQUEST, "日期格式应为 yyyy-MM-dd");
        try {
            StoreDailySettlement s = cashDesk.generateSettlement(storeId, d);
            return ResponseEntity.ok(Map.of("success", true, "message", "日结单已生成", "settlement", json(s)));
        } catch (IllegalStateException e) {
            return err(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @ResponseBody
    @PostMapping("/service/settlement/lock/{id}")
    public ResponseEntity<Map<String, Object>> lock(@PathVariable Long id) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        if (!ROLES_MANAGER.contains(role())) return err(HttpStatus.FORBIDDEN, "仅店长可锁定日结单");
        try {
            StoreDailySettlement s = cashDesk.lockSettlement(storeId, id, SessionUtils.currentUser());
            return ResponseEntity.ok(Map.of("success", true, "message", "日结单已锁定", "settlement", json(s)));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return err(HttpStatus.CONFLICT, e.getMessage());
        }
    }

    @ResponseBody
    @PostMapping("/service/settlement/unlock/{id}")
    public ResponseEntity<Map<String, Object>> unlock(@PathVariable Long id,
                                                       @RequestBody(required = false) Map<String, Object> body) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        if (!ROLES_MANAGER.contains(role())) return err(HttpStatus.FORBIDDEN, "仅店长可解锁日结单");
        try {
            StoreDailySettlement s = cashDesk.unlockSettlement(storeId, id, SessionUtils.currentUser(), str(body, "reason"));
            return ResponseEntity.ok(Map.of("success", true, "message", "日结单已解锁", "settlement", json(s)));
        } catch (IllegalStateException | IllegalArgumentException e) {
            return err(HttpStatus.BAD_REQUEST, e.getMessage());
        }
    }

    /** 日结单详情：单据汇总 + 当日逐单明细 */
    @ResponseBody
    @GetMapping("/service/settlement/detail/{id}")
    public ResponseEntity<Map<String, Object>> detail(@PathVariable Long id) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (storeId == null) return err(HttpStatus.BAD_REQUEST, "当前账号未绑定门店");
        StoreDailySettlement s = cashDesk.getSettlement(storeId, id);
        if (s == null) return err(HttpStatus.NOT_FOUND, "日结单不存在或不属于当前门店");
        Map<String, Object> out = json(s);
        LocalDateTime start = s.getSettleDate().atStartOfDay();
        StoreCashDeskService.Summary sum = cashDesk.summarize(storeId, start, start.plusDays(1));
        out.put("orders", sum.getOrders());
        out.put("refunds", sum.getRefunds());
        return ResponseEntity.ok(out);
    }

    // ───────────────────────── 工具 ─────────────────────────

    static Map<String, Object> json(StoreDailySettlement s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("storeId", s.getStoreId());
        m.put("settleDate", s.getSettleDate() != null ? s.getSettleDate().toString() : null);
        m.put("settleNo", s.getSettleNo());
        m.put("orderCount", nz(s.getOrderCount()));
        m.put("totalAmount", s.getTotalAmount());
        m.put("actualReceived", s.getActualReceived());
        m.put("refundCount", nz(s.getRefundCount()));
        m.put("refundAmount", s.getRefundAmount());
        m.put("netRevenue", s.getNetRevenue());
        m.put("cashAmount", s.getCashAmount());
        m.put("wechatAmount", s.getWechatAmount());
        m.put("alipayAmount", s.getAlipayAmount());
        m.put("otherAmount", s.getOtherAmount());
        m.put("prescriptionCount", nz(s.getPrescriptionCount()));
        m.put("frameCount", nz(s.getFrameCount()));
        m.put("lensCount", nz(s.getLensCount()));
        m.put("newMemberCount", nz(s.getNewMemberCount()));
        m.put("handoverCount", nz(s.getHandoverCount()));
        m.put("status", s.getStatus());
        m.put("statusName", StoreCashDeskService.settlementStatusName(s.getStatus()));
        m.put("lockedBy", s.getLockedBy());
        m.put("lockedByName", s.getLockedByName());
        m.put("lockedAt", StoreCashDeskService.fmt(s.getLockedAt()));
        m.put("unlockReason", s.getUnlockReason());
        m.put("unlockedBy", s.getUnlockedBy());
        m.put("unlockedAt", StoreCashDeskService.fmt(s.getUnlockedAt()));
        m.put("createdBy", s.getCreatedBy());
        m.put("createdAt", StoreCashDeskService.fmt(s.getCreatedAt()));
        m.put("updatedAt", StoreCashDeskService.fmt(s.getUpdatedAt()));
        return m;
    }

    private static LocalDate parse(String date) {
        if (date == null || date.isBlank()) return null;
        try {
            return LocalDate.parse(date.trim());
        } catch (DateTimeParseException e) {
            return null;
        }
    }
}
