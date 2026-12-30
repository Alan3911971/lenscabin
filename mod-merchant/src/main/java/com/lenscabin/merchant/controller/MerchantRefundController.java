package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.Order;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.OrderRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AfterSaleSettlementService;
import com.lenscabin.merchant.service.RefundService;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import java.math.BigDecimal;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.Optional;
import java.util.stream.Collectors;

/** 退款管理 - 售后/退款处理 */
@Controller
@RequestMapping("/merchant/refunds")
public class MerchantRefundController {

    private static final Logger log = LoggerFactory.getLogger(MerchantRefundController.class);

    private final StoreRefundRepository refundRepo;
    private final OrderRepository orderRepo;
    private final SpectacleOrderRepository spectacleOrderRepo;
    private final PaymentRecordRepository paymentRecordRepo;
    private final RefundService refundService;
    private final AfterSaleSettlementService afterSaleSettlement;

    public MerchantRefundController(StoreRefundRepository refundRepo, OrderRepository orderRepo,
                                    SpectacleOrderRepository spectacleOrderRepo,
                                    PaymentRecordRepository paymentRecordRepo, RefundService refundService,
                                    AfterSaleSettlementService afterSaleSettlement) {
        this.refundRepo = refundRepo;
        this.orderRepo = orderRepo;
        this.spectacleOrderRepo = spectacleOrderRepo;
        this.paymentRecordRepo = paymentRecordRepo;
        this.refundService = refundService;
        this.afterSaleSettlement = afterSaleSettlement;
    }

    /**
     * 按退款单 orderId 解析订单（优先 lc_spectacle_order 后台主表，回退 lc_order）
     * P0-3 修复：退款单 order_id 指向 lc_spectacle_order，原实现只用 lc_order 导致查空静默跳过
     */
    private Optional<SpectacleOrder> resolveSpectacleOrder(Long orderId) {
        if (orderId == null) return Optional.empty();
        Optional<SpectacleOrder> so = spectacleOrderRepo.findById(orderId);
        if (so.isPresent()) return so;
        // 兼容：orderId 若实为 lc_order.id，按 orderNo 反查 spectacle 订单
        return orderRepo.findById(orderId)
                .flatMap(o -> spectacleOrderRepo.findByOrderNo(o.getOrderNo()));
    }

    /**
     * 批量回填退款单的关联订单号（P0-3：优先 lc_spectacle_order）。
     *
     * <p>2026-11-09：原来是「每张退款单查一次」，列表页还在筛选之前把全店退款单跑了一遍；
     * 现在按 ID 一次 IN 查回，列表页只对本页回填。兼容路径（lc_order.id → orderNo → spectacle）
     * 只对没命中的少量 ID 生效，正常数据下一次查询就够。
     */
    private void fillOrderNos(List<StoreRefund> rows) {
        List<Long> ids = rows.stream()
                .map(StoreRefund::getOrderId)
                .filter(java.util.Objects::nonNull)
                .distinct().toList();
        if (ids.isEmpty()) return;

        Map<Long, String> noById = new java.util.HashMap<>();
        spectacleOrderRepo.findAllById(ids).forEach(o -> noById.put(o.getId(), o.getOrderNo()));

        List<Long> missing = ids.stream().filter(id -> !noById.containsKey(id)).toList();
        if (!missing.isEmpty()) {
            Map<Long, String> lcOrderNo = new java.util.HashMap<>();
            orderRepo.findAllById(missing).forEach(o -> lcOrderNo.put(o.getId(), o.getOrderNo()));
            for (Long id : missing) {
                String no = lcOrderNo.get(id);
                if (no == null) continue;
                spectacleOrderRepo.findByOrderNo(no).ifPresent(o -> noById.put(id, o.getOrderNo()));
            }
        }
        for (StoreRefund r : rows) {
            String no = noById.get(r.getOrderId());
            if (no != null) r.setOrderNo(no);
        }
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

        // 订单号只回填当前页（2026-11-09）：原来在筛选前对全店退款单逐条查库，翻一页等于几百次查询
        fillOrderNos(pageList);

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
        // 填充关联订单号和支付单号（P0-3：优先 lc_spectacle_order；transactionId 从支付流水取）
        if (refund.getOrderId() != null) {
            resolveSpectacleOrder(refund.getOrderId()).ifPresent(o -> {
                refund.setOrderNo(o.getOrderNo());
                // 如果退款单没有支付单号，从支付流水表中读取
                if (refund.getTransactionId() == null || refund.getTransactionId().isBlank()) {
                    List<PaymentRecord> prs = paymentRecordRepo.findByOrderIdOrderByCreatedAtDesc(o.getId());
                    if (!prs.isEmpty()) {
                        refund.setTransactionId(prs.get(0).getTransactionId());
                    }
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

        // 填充关联订单号（P0-3：优先 lc_spectacle_order）—— 导出要全量，但同样走批量，不逐条查
        fillOrderNos(list);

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
        // 2026-11-24 业务口径：历史「仅退款（ONLY_REFUND）」单已停用——退款一律走退货，退货运费由顾客承担。
        // PC 端只允许驳回这类历史单，不能直接通过/完成（否则等于不寄回就退钱）。
        var pre = refundRepo.findById(id).orElse(null);
        if (pre != null && "ONLY_REFUND".equals(pre.getAfterSaleType())
                && ("approve".equals(action) || "complete".equals(action))) {
            ra.addFlashAttribute("error",
                    "历史「仅退款」单已停用：退款一律走退货（退货运费由顾客承担），请在 App 售后审核里改成「退货退款」再通过");
            return "redirect:/merchant/refunds";
        }
        refundRepo.findById(id).ifPresent(r -> {
            if ("approve".equals(action)) {
                SpectacleOrder so = r.getOrderId() != null
                        ? resolveSpectacleOrder(r.getOrderId()).orElse(null) : null;
                // 2026-12-02：未发货的订单没有货可退，店主审核通过即原路退款，不再等顾客寄回
                if (so != null && isNotShipped(so)) {
                    doRefundAndComplete(r, ra);
                    return;
                }
                r.setStatus("APPROVED");
                // 同时更新关联订单状态为退款中（P0-3：lc_spectacle_order 为主，lc_order 兼容）
                if (so != null) {
                    so.setStatus("REFUNDING");
                    spectacleOrderRepo.save(so);
                }
            } else if ("complete".equals(action)) {
                r.setStatus("COMPLETED");
                // 退款完成，更新订单状态为已退款
                if (r.getOrderId() != null) {
                    resolveSpectacleOrder(r.getOrderId()).ifPresent(so -> {
                        so.setStatus("REFUNDED");
                        spectacleOrderRepo.save(so);
                        syncSiteOrderRefunded(so.getOrderNo());
                    });
                }
            } else {
                r.setStatus("REJECTED");
                r.setRejectReason(rejectReason);
            }
            r.setHandledBy(MerchantSessionUtils.currentUsername());
            refundRepo.save(r);
        });
        // 未发货直接退款的分支已经在 doRefundAndComplete 里写过结果提示，不覆盖
        if (ra.getFlashAttributes().isEmpty()) {
            ra.addFlashAttribute("success", "退款处理成功");
        }
        return "redirect:/merchant/refunds";
    }

    /**
     * 商家确认收到退货，自动完成退款
     */
    @PostMapping("/receive/{id}")
    public String receiveReturn(@PathVariable Long id, RedirectAttributes ra) {
        refundRepo.findById(id).ifPresent(r -> {
            if ("RETURN_SHIPPED".equals(r.getStatus())) {
                doRefundAndComplete(r, ra);
            } else {
                ra.addFlashAttribute("error", "当前状态不允许确认收货");
            }
        });
        return "redirect:/merchant/refunds";
    }

    /**
     * 渠道退款 amount.total 口径：微信/支付宝要求填「原支付单金额」，
     * 优先取同平台支付流水金额，其次订单实收，最后才回退订单原价合计。
     */
    static BigDecimal resolveChannelTotal(SpectacleOrder o, List<PaymentRecord> records, String platform) {
        if (records != null && platform != null) {
            for (PaymentRecord pr : records) {
                if (platform.equalsIgnoreCase(pr.getPlatform()) && pr.getAmount() != null) {
                    return pr.getAmount();
                }
            }
        }
        if (o.getActualPayAmount() != null) return o.getActualPayAmount();
        return o.getTotalAmount();
    }

    /**
     * 订单是否还没发货（无快递单号且状态未到已发货/已完成）
     * 2026-12-02：未发货的订单没有货可退，审核通过应当直接退款，不再要求顾客寄回。
     */
    private boolean isNotShipped(SpectacleOrder o) {
        String st = o.getStatus() == null ? "" : o.getStatus();
        boolean shipped = "SHIPPED".equals(st) || "COMPLETED".equals(st);
        boolean hasExpress = o.getExpressNo() != null && !o.getExpressNo().isBlank();
        return !shipped && !hasExpress;
    }

    /**
     * 执行退款并完成退款单（原「确认收货」主体逻辑，2026-12-02 抽出，供「未发货直接退款」复用）
     */
    private void doRefundAndComplete(StoreRefund r, RedirectAttributes ra) {
        Long id = r.getId();
        if (r.getOrderId() == null) {
            r.setStatus("COMPLETED");
            r.setReturnReceivedAt(java.time.LocalDateTime.now());
            r.setHandledBy(MerchantSessionUtils.currentUsername());
            refundRepo.save(r);
            ra.addFlashAttribute("success", "退款完成（无关联订单，未执行真实退款）");
            return;
        }
        Optional<SpectacleOrder> opt = resolveSpectacleOrder(r.getOrderId());
        if (opt.isEmpty()) {
            log.error("[Refund] 退款单 id={} 关联订单 {} 不存在（lc_spectacle_order/lc_order 均无）", id, r.getOrderId());
            ra.addFlashAttribute("error", "关联订单不存在，无法退款（order_id=" + r.getOrderId() + "）");
            return;
        }
        SpectacleOrder o = opt.get();
        try {
            String refundNo = "RF" + System.currentTimeMillis();
            String platform = r.getPlatform() != null ? r.getPlatform() : "WECHAT";

            // ★ 2026-10-22：先把「余额」和「券」各退回顾客账户（幂等），
            //   再算支付渠道该退多少。原来直接用退款单金额调渠道退款，
            //   券和余额抵掉的那部分会被再退一次现金 = 多退钱。
            Map<String, Object> settle = afterSaleSettlement.settle(r, o, o.getStoreId());
            BigDecimal netRefund = afterSaleSettlement.channelRefundAmount(r, o);
            log.info("[Refund] 退款单 id={} 订单={} 退款额={} 结算={} 渠道应退={}",
                    id, o.getOrderNo(), r.getRefundAmount(), settle, netRefund);

            if (netRefund.compareTo(BigDecimal.ZERO) <= 0) {
                // 全额都被余额/券抵掉了：不调渠道，直接完成，避免「零元退款」报错
                r.setStatus("COMPLETED");
                r.setReturnReceivedAt(java.time.LocalDateTime.now());
                r.setHandledBy(MerchantSessionUtils.currentUsername());
                refundRepo.save(r);
                o.setStatus("REFUNDED");
                spectacleOrderRepo.save(o);
                syncSiteOrderRefunded(o.getOrderNo());
                ra.addFlashAttribute("success",
                        "已确认收货：余额与券已退回顾客账户，本单无需支付渠道退款");
                return;
            }

            // 从支付流水表获取正确的out_trade_no（支付宝/微信支付时使用的商户订单号）
            // 以及「渠道实际收款金额」：微信退款 amount.total 必须是原支付单金额（分），
            // 不能用 o.getTotalAmount()——AI 开单自定义商品场景下它只是商品原价合计，
            // 与顾客实付（565 vs 288）不一致会导致微信拒退「退款金额超过订单金额」。
            String outTradeNo = o.getOrderNo();
            List<PaymentRecord> records = paymentRecordRepo.findByOrderIdOrderByCreatedAtDesc(o.getId());
            BigDecimal payTotal = resolveChannelTotal(o, records, platform);
            for (PaymentRecord pr : records) {
                if (platform.equalsIgnoreCase(pr.getPlatform())) {
                    outTradeNo = pr.getOutTradeNo();
                    break;
                }
            }
            log.info("[Refund] 退款单 id={} 订单={} 平台={} outTradeNo={} 渠道实收={} 渠道退款额={}",
                    id, o.getOrderNo(), platform, outTradeNo, payTotal, netRefund);

            RefundService.RefundResult result = refundService.refund(
                o.getStoreId() != null ? o.getStoreId() : 1L,
                outTradeNo,
                netRefund,
                payTotal,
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
                spectacleOrderRepo.save(o);
                syncSiteOrderRefunded(o.getOrderNo());
                log.info("[Refund] 退款单 id={} 退款成功 tx={}", id, result.getRefundTransactionId());
                ra.addFlashAttribute("success", "已确认收货，真实退款完成，退款单号: " + result.getRefundTransactionId());
            } else {
                log.error("[Refund] 退款单 id={} 真实退款失败: {}", id, result.getMessage());
                ra.addFlashAttribute("error", "真实退款失败: " + result.getMessage() + "（订单状态未变更，请检查支付配置后重试）");
            }
        } catch (Exception e) {
            log.error("[Refund] 退款单 id={} 退款异常", id, e);
            ra.addFlashAttribute("error", "退款异常: " + e.getMessage());
        }
    }

    /**
     * 退款完成时同步站点单 lc_order 状态为 REFUNDED。
     * 2026-12-30：此前只更新 lc_spectacle_order，导致同一订单在站点单侧仍显示 PAID
     *（退款单 #17/#18/#19 均如此）。按 orderNo 精确匹配，同步失败不阻断已完成的真实退款。
     */
    private void syncSiteOrderRefunded(String orderNo) {
        if (orderNo == null || orderNo.isBlank()) return;
        try {
            orderRepo.findByOrderNo(orderNo).ifPresent(lo -> {
                if (!"REFUNDED".equals(lo.getStatus())) {
                    lo.setStatus("REFUNDED");
                    orderRepo.save(lo);
                    log.info("[Refund] 站点单已同步为 REFUNDED orderNo={}", orderNo);
                }
            });
        } catch (Exception e) {
            log.warn("[Refund] 站点单状态同步失败（不影响退款结果） orderNo={} err={}", orderNo, e.getMessage());
        }
    }
}
