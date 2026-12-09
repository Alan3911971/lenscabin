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
    private final StoreFollowupRepository followupRepo;
    private final StoreNotificationRepository notifyRepo;
    private final NotificationService notificationService;

    public StoreServiceController(StoreRepairRepository repairRepo,
                                  StoreRefundRepository refundRepo,
                                  StoreFollowupRepository followupRepo,
                                  StoreNotificationRepository notifyRepo,
                                  NotificationService notificationService) {
        this.repairRepo = repairRepo;
        this.refundRepo = refundRepo;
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

    // ─── 退换货：旧入口，统一跳转到新版退款管理 ───
    @GetMapping("/refund")
    public String refundList() {
        return "redirect:/admin/store/refunds";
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
