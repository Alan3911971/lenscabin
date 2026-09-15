package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.RefundService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.stream.Collectors;

/** 退款管理 - 售后/退款处理 */
@Controller
@RequestMapping("/merchant/refunds")
public class MerchantRefundController {

    private final StoreRefundRepository refundRepo;
    private final OrderRepository orderRepo;
    private final PaymentRecordRepository paymentRecordRepo;
    private final RefundService refundService;

    public MerchantRefundController(StoreRefundRepository refundRepo, OrderRepository orderRepo,
                                    PaymentRecordRepository paymentRecordRepo, RefundService refundService) {
        this.refundRepo = refundRepo;
        this.orderRepo = orderRepo;
        this.paymentRecordRepo = paymentRecordRepo;
        this.refundService = refundService;
    }

    @GetMapping({"", "/"})
    public String refunds(@RequestParam(required = false) String orderSource,
                          @RequestParam(required = false) String afterSaleType,
                          @RequestParam(required = false) String status,
                          @RequestParam(required = false, defaultValue = "1") int page,
                          @RequestParam(required = false, defaultValue = "10") int size,
                          Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreRefund> list = storeId != null ? refundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        // 填充关联订单号
        for (StoreRefund r : list) {
            if (r.getOrderId() != null) {
                orderRepo.findById(r.getOrderId()).ifPresent(o -> r.setOrderNo(o.getOrderNo()));
            }
        }

        if (orderSource != null && !orderSource.isEmpty()) {
            list = list.stream().filter(r -> orderSource.equals(r.getOrderSource())).collect(Collectors.toList());
        }
        if (afterSaleType != null && !afterSaleType.isEmpty()) {
            list = list.stream().filter(r -> afterSaleType.equals(r.getAfterSaleType())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(r -> status.equals(r.getStatus())).collect(Collectors.toList());
        }

        // 退款统计数据
        long totalRefunds = list.size();
        long pendingCount = list.stream().filter(r -> "SUBMITTED".equals(r.getStatus())).count();
        long approvedCount = list.stream().filter(r -> "APPROVED".equals(r.getStatus())).count();
        long completedCount = list.stream().filter(r -> "COMPLETED".equals(r.getStatus())).count();
        long rejectedCount = list.stream().filter(r -> "REJECTED".equals(r.getStatus())).count();
        java.math.BigDecimal totalRefundAmount = list.stream()
                .filter(r -> r.getRefundAmount() != null)
                .map(StoreRefund::getRefundAmount)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

        // 分页
        int total = list.size();
        int totalPages = (total + size - 1) / size;
        if (totalPages < 1) totalPages = 1;
        if (page < 1) page = 1;
        if (page > totalPages) page = totalPages;
        int fromIndex = (page - 1) * size;
        int toIndex = Math.min(fromIndex + size, total);
        List<StoreRefund> pageList = fromIndex >= total ? List.of() : list.subList(fromIndex, toIndex);

        model.addAttribute("refunds", pageList);
        model.addAttribute("total", total);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("totalPages", totalPages);
        model.addAttribute("totalRefunds", totalRefunds);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("approvedCount", approvedCount);
        model.addAttribute("completedCount", completedCount);
        model.addAttribute("rejectedCount", rejectedCount);
        model.addAttribute("totalRefundAmount", totalRefundAmount);
        model.addAttribute("orderSource", orderSource);
        model.addAttribute("afterSaleType", afterSaleType);
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "退款管理");
        return "refunds";
    }

    /**
     * 退款详情页
     */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        StoreRefund refund = refundRepo.findById(id).orElse(null);
        if (refund == null) {
            return "redirect:/merchant/refunds";
        }
        // 填充关联订单号和支付单号
        if (refund.getOrderId() != null) {
            orderRepo.findById(refund.getOrderId()).ifPresent(o -> {
                refund.setOrderNo(o.getOrderNo());
                // 如果退款单没有支付单号，从订单中读取
                if (refund.getTransactionId() == null || refund.getTransactionId().isBlank()) {
                    refund.setTransactionId(o.getTransactionId());
                }
            });
        }
        model.addAttribute("refund", refund);
        model.addAttribute("pageTitle", "退款详情");
        return "refund-detail";
    }

    /**
     * 导出退款数据 Excel(CSV), 遵循当前全部筛选条件
     */
    @GetMapping("/export")
    public void exportRefunds(@RequestParam(required = false) String orderSource,
                              @RequestParam(required = false) String afterSaleType,
                              @RequestParam(required = false) String status,
                              HttpServletResponse response) throws Exception {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreRefund> list = storeId != null ? refundRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();

        // 填充关联订单号
        for (StoreRefund r : list) {
            if (r.getOrderId() != null) {
                orderRepo.findById(r.getOrderId()).ifPresent(o -> r.setOrderNo(o.getOrderNo()));
            }
        }

        if (orderSource != null && !orderSource.isEmpty()) {
            list = list.stream().filter(r -> orderSource.equals(r.getOrderSource())).collect(Collectors.toList());
        }
        if (afterSaleType != null && !afterSaleType.isEmpty()) {
            list = list.stream().filter(r -> afterSaleType.equals(r.getAfterSaleType())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(r -> status.equals(r.getStatus())).collect(Collectors.toList());
        }

        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=refunds_export.csv");
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("退款单号,订单ID,客户姓名,客户电话,退款类型,售后类型,退款原因,退款金额,状态,驳回原因,处理人,订单来源,创建时间\n");

        for (StoreRefund r : list) {
            writer.write(String.valueOf(r.getId() != null ? r.getId() : "") + ",");
            writer.write(String.valueOf(r.getOrderId() != null ? r.getOrderId() : "") + ",");
            writer.write(String.valueOf(r.getCustomerName() != null ? r.getCustomerName() : "") + ",");
            writer.write(String.valueOf(r.getCustomerPhone() != null ? r.getCustomerPhone() : "") + ",");
            writer.write(String.valueOf(r.getRefundType() != null ? r.getRefundType() : "") + ",");
            writer.write(String.valueOf(r.getAfterSaleType() != null ? r.getAfterSaleType() : "") + ",");
            writer.write(String.valueOf(r.getReason() != null ? r.getReason().replace(",", "，") : "") + ",");
            writer.write(String.valueOf(r.getRefundAmount() != null ? r.getRefundAmount() : "0") + ",");
            writer.write(String.valueOf(r.getStatus() != null ? r.getStatus() : "") + ",");
            writer.write(String.valueOf(r.getRejectReason() != null ? r.getRejectReason().replace(",", "，") : "") + ",");
            writer.write(String.valueOf(r.getHandledBy() != null ? r.getHandledBy() : "") + ",");
            writer.write(String.valueOf(r.getOrderSource() != null ? r.getOrderSource() : "") + ",");
            writer.write(String.valueOf(r.getCreatedAt() != null ? r.getCreatedAt() : "") + "\n");
        }
        writer.flush();
    }

    @PostMapping("/audit/{id}")
    public String audit(@PathVariable Long id,
                        @RequestParam String action,
                        @RequestParam(required = false) String rejectReason,
                        RedirectAttributes ra) {
        refundRepo.findById(id).ifPresent(r -> {
            if ("approve".equals(action)) {
                r.setStatus("APPROVED");
                // 同时更新关联订单状态为退款中
                if (r.getOrderId() != null) {
                    orderRepo.findById(r.getOrderId()).ifPresent(o -> {
                        o.setStatus("REFUNDING");
                        orderRepo.save(o);
                    });
                }
            } else if ("complete".equals(action)) {
                r.setStatus("COMPLETED");
                // 退款完成，更新订单状态为已退款
                if (r.getOrderId() != null) {
                    orderRepo.findById(r.getOrderId()).ifPresent(o -> {
                        o.setStatus("REFUNDED");
                        orderRepo.save(o);
                    });
                }
            } else {
                r.setStatus("REJECTED");
                r.setRejectReason(rejectReason);
            }
            r.setHandledBy(MerchantSessionUtils.currentUsername());
            refundRepo.save(r);
        });
        ra.addFlashAttribute("success", "退款处理成功");
        return "redirect:/merchant/refunds";
    }

    /**
     * 商家确认收到退货，自动完成退款
     */
    @PostMapping("/receive/{id}")
    public String receiveReturn(@PathVariable Long id, RedirectAttributes ra) {
        refundRepo.findById(id).ifPresent(r -> {
            if ("RETURN_SHIPPED".equals(r.getStatus())) {
                // 执行真实退款
                if (r.getOrderId() != null) {
                    orderRepo.findById(r.getOrderId()).ifPresent(o -> {
                        try {
                            String refundNo = "RF" + System.currentTimeMillis();
                            String platform = r.getPlatform() != null ? r.getPlatform() : "WECHAT";

                            // 从支付流水表获取正确的out_trade_no（支付宝/微信支付时使用的商户订单号）
                            String outTradeNo = o.getOrderNo();
                            List<PaymentRecord> records = paymentRecordRepo.findByOrderIdOrderByCreatedAtDesc(o.getId());
                            for (PaymentRecord pr : records) {
                                if (platform.equalsIgnoreCase(pr.getPlatform())) {
                                    outTradeNo = pr.getOutTradeNo();
                                    break;
                                }
                            }

                            RefundService.RefundResult result = refundService.refund(
                                o.getSiteId() != null ? o.getSiteId() : 1L,
                                outTradeNo,
                                r.getRefundAmount() != null ? r.getRefundAmount() : o.getTotalAmount(),
                                o.getTotalAmount(),
                                r.getReason(),
                                refundNo,
                                platform
                            );
                            if (result.isSuccess()) {
                                r.setRefundTransactionId(result.getRefundTransactionId());
                                r.setStatus("COMPLETED");
                                r.setReturnReceivedAt(java.time.LocalDateTime.now());
                                r.setHandledBy(MerchantSessionUtils.currentUsername());
                                refundRepo.save(r);
                                o.setStatus("REFUNDED");
                                orderRepo.save(o);
                                ra.addFlashAttribute("success", "已确认收货，真实退款完成，退款单号: " + result.getRefundTransactionId());
                            } else {
                                ra.addFlashAttribute("error", "真实退款失败: " + result.getMessage() + "（订单状态未变更，请检查支付配置后重试）");
                            }
                        } catch (Exception e) {
                            ra.addFlashAttribute("error", "退款异常: " + e.getMessage());
                        }
                    });
                } else {
                    r.setStatus("COMPLETED");
                    r.setReturnReceivedAt(java.time.LocalDateTime.now());
                    r.setHandledBy(MerchantSessionUtils.currentUsername());
                    refundRepo.save(r);
                    ra.addFlashAttribute("success", "已确认收货，退款完成（无关联订单，未执行真实退款）");
                }
            } else {
                ra.addFlashAttribute("error", "当前状态不允许确认收货");
            }
        });
        return "redirect:/merchant/refunds";
    }
}
