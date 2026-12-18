package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreRepairOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreRepairOrderRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.NotificationService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * 售后维修 Controller (PH1-20 §2)
 * 状态机: RECEIVED → IN_REPAIR → DONE → PICKED; 任意非终态可 CANCELLED。
 * DONE 触发取件通知(占位站内信)。保修期内(原单下单12个月内)强制 fee=0。
 */
@Controller
@RequestMapping("/admin/store/repair")
public class StoreRepairController {

    private final StoreRepairOrderRepository repairRepo;
    private final SpectacleOrderRepository orderRepo;
    private final StoreMemberRepository memberRepo;
    private final NotificationService notificationService;

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 免费维修项 */
    private static final Set<String> FREE_TYPES = Set.of("ADJUST", "CLEAN", "SCREW");

    /** 允许的状态迁移 */
    private static final Map<String, Set<String>> TRANSITIONS = Map.of(
            "RECEIVED", Set.of("IN_REPAIR", "DONE", "CANCELLED"),
            "IN_REPAIR", Set.of("DONE", "CANCELLED"),
            "DONE", Set.of("PICKED", "CANCELLED"),
            "PICKED", Set.of(),
            "CANCELLED", Set.of()
    );

    public StoreRepairController(StoreRepairOrderRepository repairRepo,
                                 SpectacleOrderRepository orderRepo,
                                 StoreMemberRepository memberRepo,
                                 NotificationService notificationService) {
        this.repairRepo = repairRepo;
        this.orderRepo = orderRepo;
        this.memberRepo = memberRepo;
        this.notificationService = notificationService;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    // ─── 列表 (status/type/phone 筛选) ───
    @GetMapping
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String type,
                       @RequestParam(required = false) String phone,
                       Model model) {
        Long storeId = currentStoreId();
        List<StoreRepairOrder> all = repairRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        // 列表页标准块指标：口径为全量维修单（status/type/phone 筛选前）
        long receivedCount = all.stream().filter(r -> "RECEIVED".equals(r.getStatus())).count();
        long inRepairCount = all.stream().filter(r -> "IN_REPAIR".equals(r.getStatus())).count();
        long doneCount = all.stream().filter(r -> "DONE".equals(r.getStatus()) || "PICKED".equals(r.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("维修单", all.size(), "accent"),
                ListStats.stat("待处理", receivedCount, "warn"),
                ListStats.stat("维修中", inRepairCount),
                ListStats.stat("已完成", doneCount, "ok")));
        if (status != null && !status.isBlank()) {
            all = all.stream().filter(r -> status.equals(r.getStatus())).toList();
        }
        if (type != null && !type.isBlank()) {
            all = all.stream().filter(r -> type.equals(r.getRepairType())).toList();
        }
        if (phone != null && !phone.isBlank()) {
            all = all.stream().filter(r -> phone.equals(r.getConsumerPhone())).toList();
        }
        model.addAttribute("repairs", all);
        model.addAttribute("filterStatus", status);
        model.addAttribute("filterType", type);
        model.addAttribute("filterPhone", phone);
        model.addAttribute("pageTitle", "售后维修");
        return "admin/store/repair-order-list";
    }

    // ─── 开单 ───
    @PostMapping("/create")
    public String create(@RequestParam String repairType,
                         @RequestParam String consumerName,
                         @RequestParam String consumerPhone,
                         @RequestParam(required = false) Long orderId,
                         @RequestParam(required = false) String frameIssue,
                         @RequestParam(required = false) String lensIssue,
                         @RequestParam(required = false) BigDecimal fee,
                         @RequestParam(required = false) String expectedDone,
                         @RequestParam(required = false) String notes,
                         RedirectAttributes ra) {
        Long storeId = currentStoreId();
        if (repairType == null || repairType.isBlank() || consumerName == null || consumerName.isBlank()
                || consumerPhone == null || consumerPhone.isBlank()) {
            ra.addFlashAttribute("error", "维修类型、姓名、电话必填");
            return "redirect:/admin/store/repair";
        }

        StoreRepairOrder r = new StoreRepairOrder();
        r.setStoreId(storeId);
        r.setRepairNo(genRepairNo(storeId));
        r.setRepairType(repairType);
        r.setConsumerName(consumerName.trim());
        r.setConsumerPhone(consumerPhone.trim());
        r.setFrameIssue(frameIssue);
        r.setLensIssue(lensIssue);
        r.setExpectedDone(expectedDone != null && !expectedDone.isBlank() ? LocalDate.parse(expectedDone) : null);
        r.setNotes(notes);

        SessionUser u = SessionUtils.currentUser();
        r.setStaffId(u != null && u.getUserId() != null ? u.getUserId() : 0L);
        r.setStaffName(u != null && u.getRealName() != null ? u.getRealName() : (u != null ? u.getUsername() : ""));

        // 关联原配镜单: 归属校验 + 保修判定 + 会员关联
        if (orderId != null) {
            SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
            if (o == null || !storeId.equals(o.getStoreId())) {
                ra.addFlashAttribute("error", "关联配镜单不存在或不属于本店");
                return "redirect:/admin/store/repair";
            }
            r.setOrderId(orderId);
            r.setMemberId(o.getMemberId());
            // 保修判定: 下单 12 个月内 → warranty=1, 强制 fee=0
            LocalDateTime warrantyCutoff = o.getCreatedAt() != null
                    ? o.getCreatedAt().plusMonths(12)
                    : LocalDateTime.now().minusYears(1);
            if (warrantyCutoff.isAfter(LocalDateTime.now())) {
                r.setWarranty(1);
                fee = BigDecimal.ZERO;
            } else {
                r.setWarranty(0);
            }
        } else {
            // 无单维修: 按手机号匹配会员兜底
            r.setWarranty(0);
            r.setMemberId(memberRepo.findByStoreIdAndPhone(storeId, consumerPhone.trim())
                    .map(m -> m.getId()).orElse(null));
        }

        // 免费项强制 fee=0
        if (FREE_TYPES.contains(repairType)) {
            fee = BigDecimal.ZERO;
        }
        r.setFee(fee != null ? fee : BigDecimal.ZERO);
        r.setStatus("RECEIVED");
        repairRepo.save(r);
        ra.addFlashAttribute("success", "维修单 " + r.getRepairNo() + " 已开单"
                + (r.getWarranty() == 1 ? "（保修期内，费用0）" : ""));
        return "redirect:/admin/store/repair";
    }

    // ─── 状态推进 (状态机校验) ───
    @PostMapping("/status/{id}")
    public String changeStatus(@PathVariable Long id,
                               @RequestParam String toStatus,
                               @RequestParam(required = false) String solutionDesc,
                               @RequestParam(required = false) String expectedDone,
                               @RequestParam(required = false) String notes,
                               RedirectAttributes ra) {
        StoreRepairOrder r = repairRepo.findById(id).orElse(null);
        if (r == null) {
            ra.addFlashAttribute("error", "维修单不存在");
            return "redirect:/admin/store/repair";
        }
        if (!TRANSITIONS.getOrDefault(r.getStatus(), Set.of()).contains(toStatus)) {
            ra.addFlashAttribute("error", "非法状态流转: " + r.getStatus() + " → " + toStatus);
            return "redirect:/admin/store/repair";
        }
        r.setStatus(toStatus);
        if (solutionDesc != null && !solutionDesc.isBlank()) {
            r.setNotes(solutionDesc);
        }
        if (expectedDone != null && !expectedDone.isBlank()) {
            r.setExpectedDone(LocalDate.parse(expectedDone));
        }
        if (notes != null && !notes.isBlank()) {
            r.setNotes(notes);
        }
        if ("DONE".equals(toStatus)) {
            r.setFinishedAt(LocalDateTime.now());
            // 完成触发取件通知(占位), 标记已通知
            r.setNotifyStatus("SENT");
            notifyRepairDone(r);
        }
        repairRepo.save(r);
        ra.addFlashAttribute("success", "维修单 " + r.getRepairNo() + " 已更新为 " + toStatus);
        return "redirect:/admin/store/repair";
    }

    // ─── 重发取件通知 ───
    @PostMapping("/notify/{id}")
    public String resendNotify(@PathVariable Long id, RedirectAttributes ra) {
        StoreRepairOrder r = repairRepo.findById(id).orElse(null);
        if (r == null) {
            ra.addFlashAttribute("error", "维修单不存在");
            return "redirect:/admin/store/repair";
        }
        if (!"DONE".equals(r.getStatus())) {
            ra.addFlashAttribute("error", "仅已完成维修可发送取件通知");
            return "redirect:/admin/store/repair";
        }
        r.setNotifyStatus("SENT");
        repairRepo.save(r);
        notifyRepairDone(r);
        ra.addFlashAttribute("success", "取件通知已重发");
        return "redirect:/admin/store/repair";
    }

    /** 维修完成通知 (PH1-21): 走 lc_notification + 模板 REPAIR_DONE, 失败不阻断业务 */
    private void notifyRepairDone(StoreRepairOrder r) {
        try {
            notificationService.notify(r.getStoreId(), null, "REPAIR_DONE",
                    Map.of("customerName", r.getConsumerName() != null ? r.getConsumerName() : "",
                           "repairType", r.getRepairType() != null ? r.getRepairType() : "维修"),
                    "repair_order", r.getId());
        } catch (Exception e) {
            // 忽略: 通知失败不影响维修主流程
        }
    }

    // ─── 确认取件 ───
    @PostMapping("/pickup/{id}")
    public String pickup(@PathVariable Long id, @RequestParam String pickedBy, RedirectAttributes ra) {
        StoreRepairOrder r = repairRepo.findById(id).orElse(null);
        if (r == null) {
            ra.addFlashAttribute("error", "维修单不存在");
            return "redirect:/admin/store/repair";
        }
        if (!"DONE".equals(r.getStatus())) {
            ra.addFlashAttribute("error", "仅已完成维修可确认取件");
            return "redirect:/admin/store/repair";
        }
        r.setStatus("PICKED");
        r.setPickedAt(LocalDateTime.now());
        r.setPickedBy(pickedBy);
        repairRepo.save(r);
        ra.addFlashAttribute("success", "已确认取件");
        return "redirect:/admin/store/repair";
    }

    // ─── 详情 (JSON, 弹窗) ───
    @ResponseBody
    @GetMapping("/detail/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Map<String, Object> out = new LinkedHashMap<>();
        StoreRepairOrder r = repairRepo.findById(id).orElse(null);
        if (r == null) {
            out.put("success", false);
            out.put("error", "维修单不存在");
            return out;
        }
        out.put("success", true);
        out.put("repair", r);
        return out;
    }

    /** 维修单号: R+yyyyMMdd+4位序号 */
    private String genRepairNo(Long storeId) {
        String prefix = "R" + LocalDate.now().format(NO_DATE);
        long seq = repairRepo.countByStoreIdAndRepairNoStartingWith(storeId, prefix) + 1;
        return prefix + String.format("%04d", seq);
    }
}
