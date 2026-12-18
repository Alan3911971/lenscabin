package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.RefundAiReview;
import com.lenscabin.common.entity.RefundReviewer;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.RefundAiReviewRepository;
import com.lenscabin.common.repository.RefundReviewerRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.util.ListStats;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * 门店后台 — 退款管理 + 退款AI初审（LC-REFUND 完整版）
 *
 * 链路：C端 aftersale/create 提交退费 → AI 初审（资格/金额/运费校验）
 *       → 推送绑定审核成员 → 本页查看初审意见 → 人工审核(approve/reject)
 *       → 顾客填退货物流 → 商家确认收货 → 退款执行(complete)
 */
@Controller
@RequestMapping("/admin/store/refunds")
public class StoreRefundsPageController {

    private static final Logger log = LoggerFactory.getLogger(StoreRefundsPageController.class);

    private final StoreRefundRepository refundRepo;
    private final RefundAiReviewRepository reviewRepo;
    private final RefundReviewerRepository reviewerRepo;
    private final StoreStaffRepository staffRepo;

    public StoreRefundsPageController(StoreRefundRepository refundRepo,
                                      RefundAiReviewRepository reviewRepo,
                                      RefundReviewerRepository reviewerRepo,
                                      StoreStaffRepository staffRepo) {
        this.refundRepo = refundRepo;
        this.reviewRepo = reviewRepo;
        this.reviewerRepo = reviewerRepo;
        this.staffRepo = staffRepo;
    }

    /** 退款列表状态（与 lc_store_refund.status 一致） */
    static final List<String> REFUND_STATUSES = List.of("SUBMITTED", "APPROVED", "RETURN_SHIPPED", "COMPLETED", "REJECTED");

    /** 退款列表（含 AI 初审结论）；status/keyword 为空时返回全部 */
    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<StoreRefund> all = refundRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        String currentStatus = (status == null || !REFUND_STATUSES.contains(status)) ? "ALL" : status;
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim();

        List<StoreRefund> refunds = all.stream()
                .filter(r -> "ALL".equals(currentStatus) || currentStatus.equals(r.getStatus()))
                .filter(r -> kw == null || matchesRefund(r, kw))
                .toList();

        Map<String, Long> statusCounts = all.stream().collect(
                Collectors.groupingBy(r -> r.getStatus() == null ? "" : r.getStatus(), Collectors.counting()));

        // 初审意见 map（refundId → review）
        Map<Long, RefundAiReview> reviews = new HashMap<>();
        for (StoreRefund r : refunds) {
            reviewRepo.findByRefundId(r.getId()).ifPresent(v -> reviews.put(r.getId(), v));
        }
        BigDecimal completedAmount = all.stream()
                .filter(r -> "COMPLETED".equals(r.getStatus()))
                .map(r -> r.getRefundAmount() == null ? BigDecimal.ZERO : r.getRefundAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("refunds", refunds);
        model.addAttribute("reviews", reviews);
        model.addAttribute("currentStatus", currentStatus);
        model.addAttribute("keyword", kw);
        model.addAttribute("countAll", all.size());
        model.addAttribute("countSubmitted", statusCounts.getOrDefault("SUBMITTED", 0L));
        model.addAttribute("countApproved", statusCounts.getOrDefault("APPROVED", 0L));
        model.addAttribute("countShipped", statusCounts.getOrDefault("RETURN_SHIPPED", 0L));
        model.addAttribute("countCompleted", statusCounts.getOrDefault("COMPLETED", 0L));
        model.addAttribute("countRejected", statusCounts.getOrDefault("REJECTED", 0L));
        model.addAttribute("completedAmount", completedAmount);
        // 列表页标准块指标：口径为全量退款申请（status/keyword 筛选前）
        long pendingCount = statusCounts.getOrDefault("SUBMITTED", 0L)
                + statusCounts.getOrDefault("APPROVED", 0L)
                + statusCounts.getOrDefault("RETURN_SHIPPED", 0L);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("退款申请", all.size(), "accent"),
                ListStats.stat("待处理", pendingCount, "warn",
                        "待审核 " + statusCounts.getOrDefault("SUBMITTED", 0L)
                                + " · 待寄回 " + statusCounts.getOrDefault("APPROVED", 0L)
                                + " · 已寄回 " + statusCounts.getOrDefault("RETURN_SHIPPED", 0L), ""),
                ListStats.stat("已驳回", statusCounts.getOrDefault("REJECTED", 0L), "danger"),
                ListStats.stat("已退款金额", String.format("¥%,.2f", completedAmount), "ok",
                        statusCounts.getOrDefault("COMPLETED", 0L) + " 笔已执行退款", "")));
        model.addAttribute("reviewerCount", reviewerRepo.findByStoreIdOrderByCreatedAtAsc(storeId).size());
        model.addAttribute("pageTitle", "退款管理");
        return "admin/store/refund-list";
    }

    /** 关键字匹配订单号、顾客姓名、手机号、退款原因 */
    private static boolean matchesRefund(StoreRefund r, String kw) {
        String k = kw.toLowerCase();
        return containsText(r.getOrderNo(), k) || containsText(r.getCustomerName(), k)
                || containsText(r.getCustomerPhone(), k) || containsText(r.getReason(), k);
    }

    private static boolean containsText(String s, String kw) {
        return s != null && s.toLowerCase().contains(kw);
    }

    /** 退款详情（含 AI 初审意见 + 审核操作） */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        StoreRefund refund = refundRepo.findById(id).orElse(null);
        if (refund == null) {
            return "redirect:/admin/store/refunds";
        }
        RefundAiReview review = reviewRepo.findByRefundId(id).orElse(null);
        model.addAttribute("refund", refund);
        model.addAttribute("review", review);
        model.addAttribute("pageTitle", "退款审核 #" + id);
        return "admin/store/refund-detail";
    }

    /** 人工审核：approve / reject */
    @PostMapping("/{id}/audit")
    public String audit(@PathVariable Long id,
                        @RequestParam String action,
                        @RequestParam(required = false) String remark,
                        RedirectAttributes ra) {
        StoreRefund refund = refundRepo.findById(id).orElse(null);
        if (refund == null) {
            ra.addFlashAttribute("error", "退款记录不存在");
            return "redirect:/admin/store/refunds";
        }
        boolean approved = "approve".equals(action);
        if (approved) {
            refund.setStatus("APPROVED");
            refund.setHandledBy(SessionUtils.currentUsername());
        } else {
            refund.setStatus("REJECTED");
            refund.setRejectReason(remark);
            refund.setHandledBy(SessionUtils.currentUsername());
        }
        refundRepo.save(refund);

        // 回写 AI 初审单
        RefundAiReview review = reviewRepo.findByRefundId(id).orElse(new RefundAiReview());
        review.setRefundId(id);
        review.setStoreId(refund.getStoreId());
        review.setAuditConclusion(approved ? "APPROVE" : "REJECT");
        review.setAuditRemark(remark);
        review.setReviewedBy(SessionUtils.currentUsername());
        review.setReviewedAt(LocalDateTime.now());
        reviewRepo.save(review);

        log.info("[退款审核] refundId={} action={} by={}", id, action, SessionUtils.currentUsername());
        ra.addFlashAttribute("success", approved ? "已通过，等待顾客退货" : "已驳回");
        return "redirect:/admin/store/refunds/" + id;
    }

    /** 退款执行完成（商家确认收货后打款） */
    @PostMapping("/{id}/complete")
    public String complete(@PathVariable Long id, RedirectAttributes ra) {
        StoreRefund refund = refundRepo.findById(id).orElse(null);
        if (refund != null) {
            refund.setStatus("COMPLETED");
            refundRepo.save(refund);
            RefundAiReview review = reviewRepo.findByRefundId(id).orElse(null);
            if (review != null) {
                review.setRefundExecuted(true);
                reviewRepo.save(review);
            }
            ra.addFlashAttribute("success", "退款已执行，流程完成");
        }
        return "redirect:/admin/store/refunds/" + id;
    }

    // ── 审核成员绑定 ──

    /** 审核成员绑定页 */
    @GetMapping("/reviewers")
    public String reviewers(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        List<RefundReviewer> bound = reviewerRepo.findByStoreIdOrderByCreatedAtAsc(storeId);
        List<StoreStaff> allStaff = staffRepo.findByStoreIdOrderByIdAsc(storeId);
        List<Long> boundStaffIds = bound.stream().map(RefundReviewer::getStaffId).collect(Collectors.toList());
        model.addAttribute("bound", bound);
        model.addAttribute("allStaff", allStaff);
        model.addAttribute("boundStaffIds", boundStaffIds);
        model.addAttribute("pageTitle", "退款审核成员");
        return "admin/store/refund-reviewers";
    }

    /** 保存绑定（多选店员） */
    @PostMapping("/reviewers/save")
    public String reviewersSave(@RequestParam(required = false) List<Long> staffIds,
                                RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        // 全量重建：先清后绑
        for (RefundReviewer rv : reviewerRepo.findByStoreIdOrderByCreatedAtAsc(storeId)) {
            reviewerRepo.delete(rv);
        }
        if (staffIds != null) {
            for (Long sid : staffIds) {
                StoreStaff staff = staffRepo.findById(sid).orElse(null);
                if (staff == null) continue;
                RefundReviewer rv = new RefundReviewer();
                rv.setStoreId(storeId);
                rv.setStaffId(sid);
                rv.setStaffName(staff.getRealName() != null ? staff.getRealName() : staff.getUsername());
                rv.setPhone(staff.getPhone());
                reviewerRepo.save(rv);
            }
        }
        ra.addFlashAttribute("success", "退款审核成员已更新");
        return "redirect:/admin/store/refunds/reviewers";
    }
}
