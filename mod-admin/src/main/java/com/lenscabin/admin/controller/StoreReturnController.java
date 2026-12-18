package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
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
 * 退换货 Controller (PH1-20 §3)
 * 状态机: PENDING →(MANAGER审核)→ APPROVED / REJECTED; APPROVED → REFUNDED(退款) / DONE(换货)。
 * 金额约束: 单笔退款 ≤ 原单实付 − 该单历史已退总额; 全额退联动原单 status=REFUNDED。
 * 退款方式: CASH/WALLET 即时完成; ORIGINAL 记账置 REFUNDING(真实退款依赖 P1-8 商户号, blocked)。
 */
@Controller
@RequestMapping("/admin/store/return")
public class StoreReturnController {

    private final StoreReturnOrderRepository returnRepo;
    private final SpectacleOrderRepository orderRepo;
    private final MemberWalletRepository walletRepo;
    private final WalletTransactionRepository walletTxRepo;
    private final StoreMemberRepository memberRepo;
    private final NotificationService notificationService;

    private static final DateTimeFormatter NO_DATE = DateTimeFormatter.ofPattern("yyyyMMdd");

    /** 审核权限: 仅店长 */
    private static final String REFUND_MODULE = "refund";

    /** 已占用金额的状态(待审/已退) */
    private static final Set<String> CONSUMED = Set.of("APPROVED", "REFUNDING", "REFUNDED", "DONE");

    public StoreReturnController(StoreReturnOrderRepository returnRepo,
                                 SpectacleOrderRepository orderRepo,
                                 MemberWalletRepository walletRepo,
                                 WalletTransactionRepository walletTxRepo,
                                 StoreMemberRepository memberRepo,
                                 NotificationService notificationService) {
        this.returnRepo = returnRepo;
        this.orderRepo = orderRepo;
        this.walletRepo = walletRepo;
        this.walletTxRepo = walletTxRepo;
        this.memberRepo = memberRepo;
        this.notificationService = notificationService;
    }

    private Long currentStoreId() {
        Long storeId = SessionUtils.currentStoreId();
        return storeId != null ? storeId : 1L;
    }

    private boolean isManager() {
        SessionUser u = SessionUtils.currentUser();
        return u != null && ("STORE_MANAGER".equals(u.getRole()) || u.isSaasAdmin());
    }

    // ─── 列表 ───
    @GetMapping
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String type,
                       Model model) {
        Long storeId = currentStoreId();
        List<StoreReturnOrder> all = returnRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        // 列表页标准块指标：口径为全量退换单（status/type 筛选前）
        long pendingCount = all.stream().filter(r -> "PENDING".equals(r.getStatus())).count();
        long doneCount = all.stream().filter(r -> "REFUNDED".equals(r.getStatus()) || "DONE".equals(r.getStatus())).count();
        long rejectedCount = all.stream().filter(r -> "REJECTED".equals(r.getStatus())).count();
        BigDecimal refundSum = all.stream()
                .map(r -> r.getRefundAmount() == null ? BigDecimal.ZERO : r.getRefundAmount())
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("退换单总数", all.size(), "accent"),
                ListStats.stat("待审核", pendingCount, "warn"),
                ListStats.stat("已完成", doneCount, "ok"),
                ListStats.stat("已拒绝", rejectedCount, "danger"),
                ListStats.stat("申请退款金额", String.format("¥%,.2f", refundSum))));
        if (status != null && !status.isBlank()) {
            all = all.stream().filter(r -> status.equals(r.getStatus())).toList();
        }
        if (type != null && !type.isBlank()) {
            all = all.stream().filter(r -> type.equals(r.getReturnType())).toList();
        }
        model.addAttribute("returns", all);
        model.addAttribute("filterStatus", status);
        model.addAttribute("filterType", type);
        model.addAttribute("isManager", isManager());
        model.addAttribute("pageTitle", "退换货管理");
        return "admin/store/return-order-list";
    }

    // ─── 申请 ───
    @PostMapping("/create")
    public String create(@RequestParam Long orderId,
                         @RequestParam String returnType,
                         @RequestParam String reason,
                         @RequestParam BigDecimal refundAmount,
                         @RequestParam(required = false, defaultValue = "ORIGINAL") String refundMethod,
                         @RequestParam(required = false) String reasonDetail,
                         RedirectAttributes ra) {
        Long storeId = currentStoreId();
        SpectacleOrder o = orderRepo.findById(orderId).orElse(null);
        if (o == null || !storeId.equals(o.getStoreId())) {
            ra.addFlashAttribute("error", "原配镜单不存在或不属于本店");
            return "redirect:/admin/store/return";
        }
        if (!"PICKED_UP".equals(o.getStatus()) && !"COMPLETED".equals(o.getStatus())) {
            ra.addFlashAttribute("error", "仅已取镜/已完成的订单可申请退换货(当前状态: " + o.getStatus() + ")");
            return "redirect:/admin/store/return";
        }
        if (returnType == null || returnType.isBlank() || reason == null || reason.isBlank()) {
            ra.addFlashAttribute("error", "退换类型与原因必填");
            return "redirect:/admin/store/return";
        }
        // 2026-11-24 业务口径：不再受理「仅退款（REFUND）」——退款一律走退货，退货运费由顾客承担。
        // 历史 REFUND 退单保留可查，但不允许新建。
        if ("REFUND".equalsIgnoreCase(returnType.trim())) {
            ra.addFlashAttribute("error",
                    "不提供仅退款：退款一律走退货流程（退货运费由顾客承担），请选择「退货退款」或「换货」");
            return "redirect:/admin/store/return";
        }
        BigDecimal originalPay = o.getActualPayAmount() != null ? o.getActualPayAmount()
                : (o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO);
        BigDecimal consumed = alreadyRefunded(storeId, orderId);
        BigDecimal remaining = originalPay.subtract(consumed);
        if (refundAmount == null || refundAmount.signum() <= 0) {
            ra.addFlashAttribute("error", "退款金额必须大于0");
            return "redirect:/admin/store/return";
        }
        if (refundAmount.compareTo(remaining) > 0) {
            ra.addFlashAttribute("error", "退款金额超限: 原单实付 " + originalPay
                    + "，已退 " + consumed + "，可退 " + remaining);
            return "redirect:/admin/store/return";
        }

        StoreReturnOrder r = new StoreReturnOrder();
        r.setStoreId(storeId);
        r.setReturnNo(genReturnNo(storeId));
        r.setOrderId(orderId);
        r.setMemberId(o.getMemberId());
        r.setReturnType(returnType);
        r.setReason(reason);
        r.setReasonDetail(reasonDetail);
        r.setRefundAmount(refundAmount);
        r.setRefundMethod(refundMethod != null && !refundMethod.isBlank() ? refundMethod : "ORIGINAL");
        SessionUser u = SessionUtils.currentUser();
        r.setApplyBy(u != null && u.getUserId() != null ? u.getUserId() : 0L);
        r.setApplyByName(u != null && u.getRealName() != null ? u.getRealName() : (u != null ? u.getUsername() : ""));
        r.setStatus("PENDING");
        returnRepo.save(r);
        ra.addFlashAttribute("success", "退换申请 " + r.getReturnNo() + " 已提交，待店长审核");
        return "redirect:/admin/store/return";
    }

    // ─── 审核 (MANAGER only) ───
    @PostMapping("/audit/{id}")
    public String audit(@PathVariable Long id, @RequestParam String action,
                        @RequestParam(required = false) String auditNote,
                        RedirectAttributes ra) {
        if (!isManager()) {
            ra.addFlashAttribute("error", "仅店长可审核退换货");
            return "redirect:/admin/store/return";
        }
        StoreReturnOrder r = returnRepo.findById(id).orElse(null);
        if (r == null) {
            ra.addFlashAttribute("error", "退换单不存在");
            return "redirect:/admin/store/return";
        }
        if (!"PENDING".equals(r.getStatus())) {
            ra.addFlashAttribute("error", "仅待审核状态可处理");
            return "redirect:/admin/store/return";
        }
        SessionUser u = SessionUtils.currentUser();
        r.setAuditBy(u != null && u.getUserId() != null ? u.getUserId() : 0L);
        r.setAuditByName(u != null && u.getRealName() != null ? u.getRealName() : (u != null ? u.getUsername() : ""));
        r.setAuditNote(auditNote);
        r.setAuditedAt(LocalDateTime.now());
        if ("approve".equals(action)) {
            r.setStatus("APPROVED");
            ra.addFlashAttribute("success", "已同意 " + r.getReturnNo() + "，可执行退款");
        } else {
            r.setStatus("REJECTED");
            ra.addFlashAttribute("success", "已拒绝 " + r.getReturnNo());
        }
        returnRepo.save(r);
        try {
            notificationService.sendReturnResult(r.getStoreId(), r.getReturnNo(), "approve".equals(action), auditNote);
        } catch (Exception e) {
            // 忽略: 通知失败不影响审核主流程
        }
        return "redirect:/admin/store/return";
    }

    // ─── 执行退款 ───
    @PostMapping("/refund/{id}")
    public String refund(@PathVariable Long id, RedirectAttributes ra) {
        StoreReturnOrder r = returnRepo.findById(id).orElse(null);
        if (r == null) {
            ra.addFlashAttribute("error", "退换单不存在");
            return "redirect:/admin/store/return";
        }
        if ("REFUNDING".equals(r.getStatus())) {
            // 原路重试: 仅当已接通真实渠道后执行, 一期直接跳过
            ra.addFlashAttribute("error", "原路退款依赖微信/支付宝商户号(P1-8 未接通)，暂不可执行");
            return "redirect:/admin/store/return";
        }
        if (!"APPROVED".equals(r.getStatus())) {
            ra.addFlashAttribute("error", "仅已审核通过的退换单可退款");
            return "redirect:/admin/store/return";
        }
        String method = r.getRefundMethod();
        if ("CASH".equals(method) || "WALLET".equals(method)) {
            // 现金/钱包即时完成
            if ("WALLET".equals(method) && !refundToWallet(r)) {
                ra.addFlashAttribute("error", "会员钱包退款失败: 原单无会员关联");
                return "redirect:/admin/store/return";
            }
            r.setStatus("REFUNDED");
            r.setRefundedAt(LocalDateTime.now());
            returnRepo.save(r);
            linkOriginalOrder(r);
            ra.addFlashAttribute("success", "退款成功，已入账(" + method + ")");
        } else {
            // 原路: 真实退款依赖 P1-8, 记账待退
            r.setStatus("REFUNDING");
            returnRepo.save(r);
            ra.addFlashAttribute("success", "已登记原路退款，待支付渠道接通后自动执行");
        }
        return "redirect:/admin/store/return";
    }

    /** 钱包退款: 加余额 + 记流水 */
    private boolean refundToWallet(StoreReturnOrder r) {
        if (r.getMemberId() == null) return false;
        Long storeId = r.getStoreId();
        MemberWallet w = walletRepo.findByMemberIdAndStoreId(r.getMemberId(), storeId).orElse(null);
        if (w == null) {
            w = new MemberWallet();
            w.setMemberId(r.getMemberId());
            w.setStoreId(storeId);
            w.setCashBalance(BigDecimal.ZERO);
            w.setBonusBalance(BigDecimal.ZERO);
            w.setFrozenBalance(BigDecimal.ZERO);
        }
        w.setCashBalance(w.getCashBalance().add(r.getRefundAmount()));
        walletRepo.save(w);

        WalletTransaction tx = new WalletTransaction();
        tx.setWalletId(w.getId());
        tx.setTxType("REFUND");
        tx.setAmount(r.getRefundAmount());
        tx.setBalanceAfter(w.getCashBalance());
        tx.setAccountType("CASH");
        tx.setSourceOrderId(r.getOrderId());
        tx.setRemark("退换货退款 " + r.getReturnNo());
        walletTxRepo.save(tx);
        return true;
    }

    /** 全额退 → 联动原单 status=REFUNDED; 部分退 → 原单状态不变 */
    private void linkOriginalOrder(StoreReturnOrder r) {
        SpectacleOrder o = orderRepo.findById(r.getOrderId()).orElse(null);
        if (o == null) return;
        BigDecimal originalPay = o.getActualPayAmount() != null ? o.getActualPayAmount()
                : (o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO);
        if (r.getRefundAmount().compareTo(originalPay) >= 0) {
            o.setStatus("REFUNDED");
            orderRepo.save(o);
        }
    }

    /** 换货回填新单 → DONE */
    @PostMapping("/exchange/{id}")
    public String exchange(@PathVariable Long id, @RequestParam Long newOrderId, RedirectAttributes ra) {
        StoreReturnOrder r = returnRepo.findById(id).orElse(null);
        if (r == null) {
            ra.addFlashAttribute("error", "退换单不存在");
            return "redirect:/admin/store/return";
        }
        if (!"APPROVED".equals(r.getStatus())) {
            ra.addFlashAttribute("error", "仅已审核通过的换货单可回填新单");
            return "redirect:/admin/store/return";
        }
        SpectacleOrder n = orderRepo.findById(newOrderId).orElse(null);
        if (n == null || !r.getStoreId().equals(n.getStoreId())) {
            ra.addFlashAttribute("error", "新配镜单不存在或不属于本店");
            return "redirect:/admin/store/return";
        }
        r.setNewOrderId(newOrderId);
        r.setStatus("DONE");
        returnRepo.save(r);
        ra.addFlashAttribute("success", "换货完成，已关联新单 " + n.getOrderNo());
        return "redirect:/admin/store/return";
    }

    // ─── 详情 ───
    @ResponseBody
    @GetMapping("/detail/{id}")
    public Map<String, Object> detail(@PathVariable Long id) {
        Map<String, Object> out = new LinkedHashMap<>();
        StoreReturnOrder r = returnRepo.findById(id).orElse(null);
        if (r == null) {
            out.put("success", false);
            out.put("error", "退换单不存在");
            return out;
        }
        out.put("success", true);
        out.put("return", r);
        SpectacleOrder o = orderRepo.findById(r.getOrderId()).orElse(null);
        if (o != null) {
            out.put("orderNo", o.getOrderNo());
            out.put("consumerName", o.getConsumerName());
            out.put("consumerPhone", o.getConsumerPhone());
            BigDecimal originalPay = o.getActualPayAmount() != null ? o.getActualPayAmount()
                    : (o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO);
            out.put("originalPay", originalPay);
            out.put("consumed", alreadyRefunded(r.getStoreId(), r.getOrderId()));
        }
        return out;
    }

    /** 该单历史已占用退款总额 */
    private BigDecimal alreadyRefunded(Long storeId, Long orderId) {
        return returnRepo.findByStoreIdAndOrderIdOrderByCreatedAtDesc(storeId, orderId).stream()
                .filter(x -> CONSUMED.contains(x.getStatus()))
                .map(StoreReturnOrder::getRefundAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** 退单号: T+yyyyMMdd+4位序号 */
    private String genReturnNo(Long storeId) {
        String prefix = "T" + LocalDate.now().format(NO_DATE);
        long seq = returnRepo.countByStoreIdAndReturnNoStartingWith(storeId, prefix) + 1;
        return prefix + String.format("%04d", seq);
    }
}
