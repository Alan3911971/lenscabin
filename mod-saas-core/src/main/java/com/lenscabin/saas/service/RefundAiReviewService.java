package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.RefundAiReview;
import com.lenscabin.common.entity.RefundReviewer;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.RefundAiReviewRepository;
import com.lenscabin.common.repository.RefundReviewerRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 退款 AI 初审服务（LC-REFUND 完整版）
 *
 * 原则（用户口径）：
 *   - AI 只做初审（资格/承诺/金额/运费校验），最终确认与执行必须人工；
 *   - 镜架+镜片组合套餐「不满意就退」承诺；套餐退费需承担运费（人工确认金额）；
 *   - 初审完成自动推送审核任务给门店绑定的审核成员（通知中心定向推送）。
 */
@Service
public class RefundAiReviewService {

    private static final Logger log = LoggerFactory.getLogger(RefundAiReviewService.class);

    private static final long REVIEW_WINDOW_DAYS = 30;

    private final OrderRepository orderRepo;
    private final RefundAiReviewRepository reviewRepo;
    private final RefundReviewerRepository reviewerRepo;
    private final NotificationService notificationService;

    public RefundAiReviewService(OrderRepository orderRepo,
                                 RefundAiReviewRepository reviewRepo,
                                 RefundReviewerRepository reviewerRepo,
                                 NotificationService notificationService) {
        this.orderRepo = orderRepo;
        this.reviewRepo = reviewRepo;
        this.reviewerRepo = reviewerRepo;
        this.notificationService = notificationService;
    }

    /**
     * 对退换货单执行 AI 初审：校验 → 保存初审意见 → 推送绑定审核成员。
     * 幂等：同 refundId 已有初审则更新（同一退单重审）。
     */
    public RefundAiReview review(StoreRefund refund) {
        if (refund == null || refund.getId() == null) {
            throw new IllegalArgumentException("退单不存在");
        }
        RefundAiReview review = reviewRepo.findByRefundId(refund.getId())
                .orElseGet(RefundAiReview::new);

        // ── 基础信息 ──
        review.setStoreId(refund.getStoreId());
        review.setRefundId(refund.getId());
        review.setOrderId(refund.getOrderId());
        review.setCustomerName(refund.getCustomerName());
        review.setCustomerPhone(refund.getCustomerPhone());

        // ── 资格校验 ──
        Order order = refund.getOrderId() != null ? orderRepo.findById(refund.getOrderId()).orElse(null) : null;
        boolean orderExists = order != null;
        boolean paid = order != null && order.getPayTime() != null
                && !"CANCELLED".equals(order.getStatus());
        boolean withinTime = refund.getCreatedAt() != null
                && refund.getCreatedAt().isAfter(LocalDateTime.now().minusDays(REVIEW_WINDOW_DAYS));
        // 配镜订单（有验光数据）→ 视为镜架+镜片组合套餐
        boolean isBundle = order != null && hasPrescription(order);
        boolean amountOk = refund.getRefundAmount() == null
                || (order != null && refund.getRefundAmount().compareTo(order.getTotalAmount()) <= 0);

        review.setOrderExists(orderExists);
        review.setOrderStatus(order != null ? order.getStatus() : null);
        review.setPaid(paid);
        review.setWithinTime(withinTime);
        review.setIsBundle(isBundle);
        review.setAmountOk(amountOk);
        review.setOrderNo(order != null ? order.getOrderNo() : null);
        review.setOrderAmount(order != null ? order.getTotalAmount() : null);

        // ── 金额与运费 ──
        BigDecimal suggest = refund.getRefundAmount() != null
                ? refund.getRefundAmount()
                : (order != null ? order.getTotalAmount() : BigDecimal.ZERO);
        review.setSuggestRefundAmount(suggest);
        review.setShippingDeduct(null); // 套餐退费需承担运费，运费金额由人工确认
        review.setReasonCategory(categorize(refund.getReason()));

        // ── 初审结论 ──
        String conclusion;
        String suggestion;
        if (!orderExists) {
            conclusion = "REJECT";
            suggestion = "订单不存在，无法受理退费，请人工核实后驳回或协助客户补录订单。";
        } else if (!paid) {
            conclusion = "REJECT";
            suggestion = "订单未支付，无法受理退费，请人工核实。";
        } else if (!amountOk) {
            conclusion = "REVIEW";
            suggestion = "申请金额超出订单金额，需人工确认实际应退金额。";
        } else if (!withinTime) {
            conclusion = "REVIEW";
            suggestion = "申请时间超过30天售后窗口，是否符合「镜架+镜片套餐不满意就退」承诺，请人工判断。";
        } else {
            conclusion = "PASS";
            suggestion = (isBundle
                    ? "镜架+镜片组合套餐「不满意就退」承诺适用。"
                    : "订单资格校验通过。")
                    + "请人工复核退款金额与运费扣减（套餐退费需承担运费），确认后执行退款。";
        }
        review.setConclusion(conclusion);
        review.setSuggestion(suggestion);
        reviewRepo.save(review);

        // ── 推送审核成员（定向通知，成员需先在后台绑定） ──
        pushToReviewers(review);
        log.info("[退款AI初审] refundId={} conclusion={} suggestion={}",
                refund.getId(), conclusion, suggestion);
        return review;
    }

    /** 原因归类 */
    private String categorize(String reason) {
        if (reason == null || reason.isBlank()) return "其他";
        if (reason.contains("质量") || reason.contains("破损") || reason.contains("瑕疵")) return "质量问题";
        if (reason.contains("不满") || reason.contains("不合适") || reason.contains("不喜欢")) return "不满意";
        if (reason.contains("发错") || reason.contains("错发") || reason.contains("漏发")) return "发错货";
        if (reason.contains("尺码") || reason.contains("大小")) return "尺码问题";
        return "其他";
    }

    /** 是否配镜订单（有验光数据 → 镜架+镜片组合） */
    private boolean hasPrescription(Order o) {
        return notBlank(o.getRSph()) || notBlank(o.getRCyl()) || notBlank(o.getLSph())
                || notBlank(o.getLCyl()) || notBlank(o.getPd()) || notBlank(o.getRAxis()) || notBlank(o.getLAxis());
    }

    private boolean notBlank(String s) { return s != null && !s.isBlank(); }

    /** 推送 AI 初审结果给门店绑定的审核成员 */
    private void pushToReviewers(RefundAiReview review) {
        try {
            List<RefundReviewer> reviewers = reviewerRepo.findByStoreIdOrderByCreatedAtAsc(review.getStoreId());
            if (reviewers.isEmpty()) {
                log.warn("[退款AI初审] 门店{}未绑定审核成员，未推送退款审核任务", review.getStoreId());
                return;
            }
            String conclusionText = switch (review.getConclusion() == null ? "" : review.getConclusion()) {
                case "PASS" -> "资格校验通过";
                case "REVIEW" -> "存疑待人工重点审核";
                case "REJECT" -> "初审驳回";
                default -> review.getConclusion();
            };
            for (RefundReviewer rv : reviewers) {
                notificationService.sendRefundReview(
                        review.getStoreId(), rv.getStaffId(),
                        review.getCustomerName(), review.getOrderNo(),
                        conclusionText, review.getRefundId());
            }
            log.info("[退款AI初审] 已推送{}位审核成员 (storeId={})", reviewers.size(), review.getStoreId());
        } catch (Exception e) {
            log.error("[退款AI初审] 推送审核任务异常", e); // 不阻断主流程
        }
    }
}
