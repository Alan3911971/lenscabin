package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Settlement;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** 门店后台 — 知遇会员结算 */
@Controller
@RequestMapping("/merchant/profit-settlements")
public class MerchantProfitSettlementController {

    private final SettlementRepository settlementRepo;
    private final SpectacleOrderRepository orderRepo;

    // 默认佣金比例（知遇会员结算 = 29.7%）
    private static final BigDecimal DEFAULT_COMMISSION_RATE = new BigDecimal("29.7");
    // 默认平台服务费比例（5%）
    private static final BigDecimal DEFAULT_PLATFORM_FEE_RATE = new BigDecimal("5");

    public MerchantProfitSettlementController(SettlementRepository settlementRepo, SpectacleOrderRepository orderRepo) {
        this.settlementRepo = settlementRepo;
        this.orderRepo = orderRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Settlement> settlements = storeId != null ? settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("settlements", settlements);
        model.addAttribute("pageTitle", "知遇会员分红结算");

        // 结算统计
        BigDecimal totalPending = BigDecimal.ZERO;
        BigDecimal totalPaid = BigDecimal.ZERO;
        BigDecimal paidAmount = BigDecimal.ZERO;
        long pendingCount = 0L;
        long paidCount = 0L;
        if (storeId != null) {
            BigDecimal tp = settlementRepo.sumTotalAmountByStoreIdAndStatus(storeId, "PENDING");
            BigDecimal tpd = settlementRepo.sumTotalAmountByStoreIdAndStatus(storeId, "PAID");
            BigDecimal pa = settlementRepo.sumPaidAmountByStoreIdAndStatus(storeId, "PAID");
            Long pc = settlementRepo.countByStoreIdAndStatus(storeId, "PENDING");
            Long pdc = settlementRepo.countByStoreIdAndStatus(storeId, "PAID");
            totalPending = tp != null ? tp : BigDecimal.ZERO;
            totalPaid = tpd != null ? tpd : BigDecimal.ZERO;
            paidAmount = pa != null ? pa : BigDecimal.ZERO;
            pendingCount = pc != null ? pc : 0L;
            paidCount = pdc != null ? pdc : 0L;
        }

        model.addAttribute("totalPending", totalPending);
        model.addAttribute("totalPaid", totalPaid);
        model.addAttribute("paidAmount", paidAmount);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("paidCount", paidCount);
        // 指标卡（2026-12-17 列表页标准块）：口径为全量结算单，不受页面筛选影响。
        // 数值与原先页面顶部那四张「结算统计卡片」完全同源同值，只是换成标准块外壳。
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("结算单总数", settlements.size()),
                ListStats.stat("待支付", pendingCount + " 单", "warn"),
                ListStats.stat("已支付", paidCount + " 单", "ok"),
                ListStats.stat("待付金额", "¥" + totalPending, "danger"),
                ListStats.stat("已付金额", "¥" + paidAmount, "accent")
        ));

        return "profit-settlements";
    }

    /**
     * 生成月度结算单
     */
    @PostMapping("/generate")
    public String generate(@RequestParam String period,
                           @RequestParam(required = false) BigDecimal commissionRate,
                           @RequestParam(required = false) BigDecimal platformFeeRate,
                           RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        if (storeId == null) {
            ra.addFlashAttribute("error", "未找到门店信息");
            return "redirect:/merchant/profit-settlements";
        }

        // 检查是否已存在该期间的结算单
        Settlement existing = settlementRepo.findByStoreIdAndPeriodAndType(storeId, period, "297");
        if (existing != null) {
            ra.addFlashAttribute("error", "该期间的结算单已存在：" + existing.getSettlementNo());
            return "redirect:/merchant/profit-settlements";
        }

        // 解析期间（格式：2026-07）
        int year = Integer.parseInt(period.substring(0, 4));
        int month = Integer.parseInt(period.substring(5, 7));
        LocalDateTime startDate = LocalDateTime.of(year, month, 1, 0, 0, 0);
        LocalDateTime endDate = month == 12 ?
                LocalDateTime.of(year + 1, 1, 1, 0, 0, 0) :
                LocalDateTime.of(year, month + 1, 1, 0, 0, 0);

        // 查询该期间已支付的订单
        // 如果payTime不为空，则使用payTime判断；如果payTime为空，则使用createdAt判断
        List<SpectacleOrder> orders = orderRepo.findAll().stream()
                .filter(o -> Objects.equals(o.getStoreId(), storeId))
                .filter(o -> "PAID".equals(o.getStatus()) || "COMPLETED".equals(o.getStatus()) || "已支付".equals(o.getStatus()) || "已完成".equals(o.getStatus()))
                .filter(o -> {
                    LocalDateTime orderTime = o.getPayTime() != null ? o.getPayTime() : o.getCreatedAt();
                    return orderTime != null && !orderTime.isBefore(startDate) && orderTime.isBefore(endDate);
                })
                .collect(Collectors.toList());

        if (orders.isEmpty()) {
            ra.addFlashAttribute("error", "该期间没有已支付的订单");
            return "redirect:/merchant/profit-settlements";
        }

        // 计算金额
        BigDecimal orderAmount = orders.stream()
                .map(o -> o.getActualPayAmount() != null ? o.getActualPayAmount() : (o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        BigDecimal rate = commissionRate != null ? commissionRate : DEFAULT_COMMISSION_RATE;
        BigDecimal feeRate = platformFeeRate != null ? platformFeeRate : DEFAULT_PLATFORM_FEE_RATE;

        BigDecimal commissionAmount = orderAmount.multiply(rate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal platformFee = orderAmount.multiply(feeRate).divide(new BigDecimal("100"), 2, RoundingMode.HALF_UP);
        BigDecimal netAmount = orderAmount.subtract(commissionAmount).subtract(platformFee);

        // 生成结算单号
        String settlementNo = "JS297" + period.replace("-", "") + String.format("%04d", new Random().nextInt(10000));

        // 保存结算单
        Settlement settlement = new Settlement();
        settlement.setStoreId(storeId);
        settlement.setSettlementNo(settlementNo);
        settlement.setSettlementType("297");
        settlement.setPeriod(period);
        settlement.setOrderAmount(orderAmount);
        settlement.setCommissionRate(rate);
        settlement.setCommissionAmount(commissionAmount);
        settlement.setPlatformFee(platformFee);
        settlement.setNetAmount(netAmount);
        settlement.setTotalAmount(netAmount);
        settlement.setPaidAmount(BigDecimal.ZERO);
        settlement.setStatus("PENDING");
        settlement.setOrderCount(orders.size());
        settlement.setOrderIds(orders.stream().map(o -> o.getId().toString()).collect(Collectors.joining(",")));
        settlement.setCreatedBy(MerchantSessionUtils.currentUsername());
        settlement.setCreatedAt(LocalDateTime.now());
        settlementRepo.save(settlement);

        ra.addFlashAttribute("success", "结算单已生成：" + settlementNo + "，共" + orders.size() + "笔订单，净结算金额¥" + netAmount);
        return "redirect:/merchant/profit-settlements";
    }

    /**
     * 查看结算明细
     */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        Settlement settlement = settlementRepo.findById(id).orElse(null);
        if (settlement == null) {
            model.addAttribute("error", "结算单不存在");
            return "redirect:/merchant/profit-settlements";
        }

        model.addAttribute("settlement", settlement);

        // 查询关联订单
        List<SpectacleOrder> orders;
        if (settlement.getOrderIds() != null && !settlement.getOrderIds().isEmpty()) {
            List<Long> orderIdList = Arrays.stream(settlement.getOrderIds().split(","))
                    .map(Long::parseLong)
                    .collect(Collectors.toList());
            orders = orderRepo.findAllById(orderIdList);
        } else {
            orders = List.of();
        }
        model.addAttribute("orders", orders);

        // 指标卡（2026-12-17 列表页标准块）：口径为本结算单关联的全量订单（列表口径，
        // 与上方结算单自身的金额字段是两回事，不重复口径）
        BigDecimal paySum = orders.stream()
                .map(o -> o.getActualPayAmount() != null ? o.getActualPayAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        long paidOrders = orders.stream()
                .filter(o -> "PAID".equals(o.getStatus()) || "COMPLETED".equals(o.getStatus())
                        || "已支付".equals(o.getStatus()) || "已完成".equals(o.getStatus()))
                .count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("关联订单", orders.size() + " 笔"),
                ListStats.stat("实付总额", "¥" + paySum.setScale(2, RoundingMode.HALF_UP), "accent"),
                ListStats.stat("已支付订单", paidOrders, "ok"),
                ListStats.stat("待支付订单", orders.size() - paidOrders, "warn")
        ));

        model.addAttribute("pageTitle", "结算明细 - " + settlement.getSettlementNo());
        return "profit-settlement-detail";
    }

    /**
     * 支付结算
     */
    @PostMapping("/pay/{id}")
    public String pay(@PathVariable Long id,
                      @RequestParam(required = false) String remark,
                      RedirectAttributes ra) {
        Settlement settlement = settlementRepo.findById(id).orElse(null);
        if (settlement == null) {
            ra.addFlashAttribute("error", "结算单不存在");
            return "redirect:/merchant/profit-settlements";
        }

        if (!"PENDING".equals(settlement.getStatus())) {
            ra.addFlashAttribute("error", "结算单状态不是待支付，无法支付");
            return "redirect:/merchant/profit-settlements";
        }

        // 标记为已支付
        settlement.setStatus("PAID");
        settlement.setPaidAmount(settlement.getTotalAmount());
        settlement.setPaidAt(LocalDateTime.now());
        settlement.setPaidBy(MerchantSessionUtils.currentUsername());
        if (remark != null && !remark.isEmpty()) {
            settlement.setRemark(remark);
        }
        settlementRepo.save(settlement);

        ra.addFlashAttribute("success", "结算单已支付：" + settlement.getSettlementNo() + "，支付金额¥" + settlement.getTotalAmount());
        return "redirect:/merchant/profit-settlements";
    }

    /**
     * 导出结算单（CSV格式）
     */
    @GetMapping("/export/{id}")
    @ResponseBody
    public String export(@PathVariable Long id) {
        Settlement settlement = settlementRepo.findById(id).orElse(null);
        if (settlement == null) {
            return "结算单不存在";
        }

        StringBuilder sb = new StringBuilder();
        sb.append("结算单号,").append(settlement.getSettlementNo()).append("\n");
        sb.append("结算类型,").append(settlement.getSettlementType()).append("\n");
        sb.append("结算期间,").append(settlement.getPeriod()).append("\n");
        sb.append("订单数量,").append(settlement.getOrderCount()).append("\n");
        sb.append("订单总金额,").append(settlement.getOrderAmount()).append("\n");
        sb.append("佣金比例,").append(settlement.getCommissionRate()).append("%\n");
        sb.append("佣金金额,").append(settlement.getCommissionAmount()).append("\n");
        sb.append("平台服务费,").append(settlement.getPlatformFee()).append("\n");
        sb.append("净结算金额,").append(settlement.getNetAmount()).append("\n");
        sb.append("状态,").append(settlement.getStatus()).append("\n");
        sb.append("创建时间,").append(settlement.getCreatedAt()).append("\n");
        sb.append("支付时间,").append(settlement.getPaidAt() != null ? settlement.getPaidAt() : "-").append("\n");
        sb.append("\n");
        sb.append("订单号,顾客姓名,顾客电话,订单金额,支付时间,状态\n");

        // 查询关联订单
        if (settlement.getOrderIds() != null && !settlement.getOrderIds().isEmpty()) {
            List<Long> orderIdList = Arrays.stream(settlement.getOrderIds().split(","))
                    .map(Long::parseLong)
                    .collect(Collectors.toList());
            List<SpectacleOrder> orders = orderRepo.findAllById(orderIdList);
            for (SpectacleOrder order : orders) {
                sb.append(order.getOrderNo()).append(",");
                sb.append(order.getConsumerName() != null ? order.getConsumerName() : "-").append(",");
                sb.append(order.getConsumerPhone() != null ? order.getConsumerPhone() : "-").append(",");
                sb.append(order.getActualPayAmount() != null ? order.getActualPayAmount() : (order.getTotalAmount() != null ? order.getTotalAmount() : "0")).append(",");
                sb.append(order.getPayTime() != null ? order.getPayTime() : "-").append(",");
                sb.append(order.getStatus()).append("\n");
            }
        }

        return sb.toString();
    }
}
