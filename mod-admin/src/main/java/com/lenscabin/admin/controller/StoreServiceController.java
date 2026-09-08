package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.saas.service.NotificationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 售后维修 + 退换货 + 交接班 + 回访 + 通知 Controller
 */
@Controller
@RequestMapping("/admin/store/service")
public class StoreServiceController {

    private final StoreRepairRepository repairRepo;
    private final StoreRefundRepository refundRepo;
    private final StoreShiftRepository shiftRepo;
    private final StoreFollowupRepository followupRepo;
    private final StoreNotificationRepository notifyRepo;
    private final NotificationService notificationService;

    public StoreServiceController(StoreRepairRepository repairRepo,
                                  StoreRefundRepository refundRepo,
                                  StoreShiftRepository shiftRepo,
                                  StoreFollowupRepository followupRepo,
                                  StoreNotificationRepository notifyRepo,
                                  NotificationService notificationService) {
        this.repairRepo = repairRepo;
        this.refundRepo = refundRepo;
        this.shiftRepo = shiftRepo;
        this.followupRepo = followupRepo;
        this.notifyRepo = notifyRepo;
        this.notificationService = notificationService;
    }

    // ─── 售后维修 ───
    @GetMapping("/repair")
    public String repairList(Model model) {
        model.addAttribute("repairs", repairRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));
        model.addAttribute("pageTitle", "售后维修");
        return "admin/store/repair-list";
    }

    @PostMapping("/repair/save")
    public String repairSave(@RequestParam String repairType,
                             @RequestParam String problemDesc,
                             @RequestParam String customerName,
                             @RequestParam String customerPhone,
                             @RequestParam(required = false) BigDecimal repairCost,
                             @RequestParam(required = false) Long orderId,
                             RedirectAttributes ra) {
        StoreRepair r = new StoreRepair();
        r.setStoreId(SessionUtils.currentStoreId()); r.setRepairType(repairType); r.setProblemDesc(problemDesc);
        r.setCustomerName(customerName); r.setCustomerPhone(customerPhone);
        r.setRepairCost(repairCost != null ? repairCost : BigDecimal.ZERO);
        r.setOrderId(orderId); r.setHandledBy("店员");
        repairRepo.save(r);
        ra.addFlashAttribute("success", "维修单创建成功");
        return "redirect:/admin/store/service/repair";
    }

    @PostMapping("/repair/status/{id}")
    public String repairStatus(@PathVariable Long id, @RequestParam String status,
                               @RequestParam(required = false) String solutionDesc,
                               RedirectAttributes ra) {
        StoreRepair r = repairRepo.findById(id).orElse(null);
        if (r != null) {
            r.setStatus(status);
            if (solutionDesc != null) r.setSolutionDesc(solutionDesc);
            if ("COMPLETED".equals(status)) r.setCompletedAt(LocalDateTime.now());
            repairRepo.save(r);
            // PH1-21: 维修完成 → 通知中心 (REPAIR_DONE)
            if ("COMPLETED".equals(status)) {
                try { notificationService.sendRepairDone(r.getStoreId(), r); }
                catch (Exception e) { /* 通知失败不影响主流程 */ }
            }
        }
        ra.addFlashAttribute("success", "维修状态已更新");
        return "redirect:/admin/store/service/repair";
    }

    // ─── 退换货 ───
    @GetMapping("/refund")
    public String refundList(Model model) {
        model.addAttribute("refunds", refundRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));
        model.addAttribute("pageTitle", "退换货管理");
        return "admin/store/refund-list";
    }

    @PostMapping("/refund/save")
    public String refundSave(@RequestParam String refundType,
                             @RequestParam String reason,
                             @RequestParam(required = false) BigDecimal refundAmount,
                             @RequestParam(required = false) Long orderId,
                             RedirectAttributes ra) {
        StoreRefund r = new StoreRefund();
        r.setStoreId(SessionUtils.currentStoreId()); r.setRefundType(refundType); r.setReason(reason);
        r.setRefundAmount(refundAmount); r.setOrderId(orderId); r.setHandledBy("店员");
        refundRepo.save(r);
        ra.addFlashAttribute("success", "退换货申请已提交");
        return "redirect:/admin/store/service/refund";
    }

    @PostMapping("/refund/approve/{id}")
    public String refundApprove(@PathVariable Long id, @RequestParam String action,
                                @RequestParam(required = false) String rejectReason,
                                RedirectAttributes ra) {
        StoreRefund r = refundRepo.findById(id).orElse(null);
        if (r != null) {
            r.setStatus("approve".equals(action) ? "APPROVED" : "REJECTED");
            r.setRejectReason(rejectReason);
            refundRepo.save(r);
        }
        ra.addFlashAttribute("success", "处理完成");
        return "redirect:/admin/store/service/refund";
    }

    // ─── 交接班 ───
    @GetMapping("/shift")
    public String shiftList(Model model) {
        model.addAttribute("shifts", shiftRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));
        model.addAttribute("pageTitle", "交接班管理");
        return "admin/store/shift-list";
    }

    @PostMapping("/shift/save")
    public String shiftSave(@RequestParam String staffName,
                            @RequestParam String shiftType,
                            @RequestParam BigDecimal cashCounted,
                            @RequestParam BigDecimal posTotal,
                            @RequestParam int orderCount,
                            @RequestParam int appointmentCount,
                            @RequestParam int repairCount,
                            @RequestParam(required = false) String handoverNote,
                            RedirectAttributes ra) {
        StoreShift s = new StoreShift();
        s.setStoreId(SessionUtils.currentStoreId()); s.setStaffName(staffName); s.setShiftType(shiftType);
        s.setCashCounted(cashCounted); s.setPosTotal(posTotal);
        s.setDifference(cashCounted.subtract(posTotal));
        s.setOrderCount(orderCount); s.setAppointmentCount(appointmentCount);
        s.setRepairCount(repairCount); s.setHandoverNote(handoverNote);
        shiftRepo.save(s);
        // PH1-21: 收班日结(CLOSE) → 通知中心 (SETTLEMENT_DONE)
        if ("CLOSE".equals(shiftType)) {
            try {
                notificationService.sendSettlementDone(s.getStoreId(),
                        staffName != null ? staffName : "店员",
                        LocalDateTime.now().toLocalDate().toString(),
                        s.getDifference());
            } catch (Exception e) { /* 通知失败不影响主流程 */ }
        }
        ra.addFlashAttribute("success", "交接班记录已保存，差异: " + s.getDifference());
        return "redirect:/admin/store/service/shift";
    }

    // ─── 回访管理 ───
    @GetMapping("/followup")
    public String followupList(Model model) {
        model.addAttribute("followups", followupRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));
        model.addAttribute("pageTitle", "回访管理");
        return "admin/store/followup-list";
    }

    @PostMapping("/followup/save")
    public String followupSave(@RequestParam String customerName,
                               @RequestParam String customerPhone,
                               @RequestParam String followupType,
                               @RequestParam String scheduledAt,
                               @RequestParam(required = false) String result,
                               @RequestParam(required = false) String satisfaction,
                               @RequestParam(required = false) Long orderId,
                               RedirectAttributes ra) {
        StoreFollowup f = new StoreFollowup();
        f.setStoreId(SessionUtils.currentStoreId()); f.setCustomerName(customerName); f.setCustomerPhone(customerPhone);
        f.setFollowupType(followupType); f.setOrderId(orderId);
        f.setScheduledAt(LocalDateTime.parse(scheduledAt));
        f.setResult(result); f.setSatisfaction(satisfaction);
        f.setStatus(result != null ? "COMPLETED" : "PENDING");
        f.setExecutedBy("店员");
        followupRepo.save(f);
        ra.addFlashAttribute("success", "回访记录已保存");
        return "redirect:/admin/store/service/followup";
    }

    // ─── 通知中心 ───
    @GetMapping("/notify")
    public String notifyList(Model model) {
        model.addAttribute("notifications", notifyRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId()));
        model.addAttribute("pageTitle", "消息中心");
        return "admin/store/notify-list";
    }
}