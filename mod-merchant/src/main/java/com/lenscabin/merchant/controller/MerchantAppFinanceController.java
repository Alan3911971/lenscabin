package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.entity.Settlement;
import com.lenscabin.common.entity.Site;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.merchant.security.RequireAppRole;
import com.lenscabin.merchant.service.MerchantAppContext;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * 店员端 App 财务只读接口（2026-11-09 新建）
 *
 * <p>为什么独立一个 Controller：{@code MerchantAppReadController} 已经 1400 多行、
 * 十几个仓储，再往里塞支付流水会让那个类的构造器继续膨胀。财务这块后续还会加
 * 对账 / 对账单，单开一个类更好读。
 *
 * <p>三条口径（与 {@code MerchantStoreController} 的 PC「消费流水」对齐，不是另起一套）：
 * <ul>
 *   <li>数据源是 {@code lc_payment_record} —— 微信 / 支付宝 / 现金 / 刷卡都写这张表。</li>
 *   <li><b>一笔订单可能有多条支付记录</b>（重复发起付款码），所以「流水笔数」≠「订单数」，
 *       页面分开说，不混为一谈。</li>
 *   <li><b>CREATED 是「已发起未支付」，不是收入</b>。合计只算 PAID，
 *       CREATED / REFUNDED 各自单独计数 —— 混进合计会把数字吹高。</li>
 * </ul>
 *
 * <p>金额涉及门店收入，整类限 {@code MANAGER}（店长/管理员），导购与普通店员都看不到。
 */
@RestController
@RequestMapping("/merchant/api/app")
public class MerchantAppFinanceController {

    private final PaymentRecordRepository paymentRepo;
    private final SettlementRepository settlementRepo;
    private final SiteRepository siteRepo;
    private final SpectacleOrderRepository orderRepo;
    private final StoreRefundRepository refundRepo;
    private final org.springframework.jdbc.core.JdbcTemplate jdbc;

    public MerchantAppFinanceController(PaymentRecordRepository paymentRepo,
                                        SettlementRepository settlementRepo,
                                        SiteRepository siteRepo,
                                        SpectacleOrderRepository orderRepo,
                                        StoreRefundRepository refundRepo,
                                        org.springframework.jdbc.core.JdbcTemplate jdbc) {
        this.paymentRepo = paymentRepo;
        this.settlementRepo = settlementRepo;
        this.siteRepo = siteRepo;
        this.orderRepo = orderRepo;
        this.refundRepo = refundRepo;
        this.jdbc = jdbc;
    }

    /**
     * 收款流水（只读）
     * GET /merchant/api/app/payments?status=PAID&amp;page=1&amp;size=30
     *
     * <p>返回体分两块：
     * <ul>
     *   <li>{@code summary}：全店<b>累计</b>口径（不受分页与 status 影响），
     *       paidTotal/paidCount/pendingCount/refundedTotal/refundedCount/allCount。</li>
     *   <li>{@code list}：当前页明细，时间倒序（paidAt 为空时退回 createdAt）。</li>
     * </ul>
     *
     * <p>不返回 {@code ticketNo} / {@code notifyRaw} / {@code codeUrl}：
     * 前两个是支付平台回调的原始报文与票据号，App 用不上且属于敏感数据；
     * codeUrl 是付款码链接，展示即等于把收款二维码发给别人。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/payments")
    public Map<String, Object> payments(@RequestParam(required = false) String status,
                                        @RequestParam(defaultValue = "1") int page,
                                        @RequestParam(defaultValue = "30") int size) {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }

        List<Long> siteIds = siteIdsOf(storeId);
        int sz = Math.max(1, Math.min(size, 50));
        int pg = Math.max(1, page);
        String st = (status == null || status.isBlank() || "ALL".equalsIgnoreCase(status))
                ? null : status.trim().toUpperCase();

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        Pageable pageable = PageRequest.of(pg - 1, sz,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id")));
        Page<PaymentRecord> result = (st != null)
                ? paymentRepo.findBySiteIdInAndStatus(siteIds, st, pageable)
                : paymentRepo.findBySiteIdIn(siteIds, pageable);
        List<PaymentRecord> flows = result.getContent();

        // 订单信息一次捞齐（避免逐条查库）
        Map<Long, SpectacleOrder> orderMap = new HashMap<>();
        List<Long> ids = new ArrayList<>();
        for (PaymentRecord p : flows) {
            if (p.getOrderId() != null) ids.add(p.getOrderId());
        }
        if (!ids.isEmpty()) {
            for (SpectacleOrder o : orderRepo.findAllById(ids)) orderMap.put(o.getId(), o);
        }

        List<Map<String, Object>> list = new ArrayList<>();
        for (PaymentRecord p : flows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("no", p.getOutTradeNo());
            m.put("platform", p.getPlatform());
            m.put("amount", p.getAmount());
            m.put("status", p.getStatus());
            m.put("desc", p.getDescription());
            m.put("at", p.getPaidAt() != null ? p.getPaidAt().toString()
                    : (p.getCreatedAt() == null ? null : p.getCreatedAt().toString()));
            SpectacleOrder o = p.getOrderId() == null ? null : orderMap.get(p.getOrderId());
            m.put("orderId", p.getOrderId());
            m.put("orderNo", o == null ? null : o.getOrderNo());
            // 客人在单据里可能只有姓名没有手机，两样都按「有就返回、没有就 null」处理
            m.put("customer", o == null ? null : o.getConsumerName());
            m.put("phone", o == null ? null : maskPhone(o.getConsumerPhone()));
            list.add(m);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        BigDecimal paid = paymentRepo.sumAmountBySiteIdInAndStatus(siteIds, "PAID");
        BigDecimal refunded = paymentRepo.sumAmountBySiteIdInAndStatus(siteIds, "REFUNDED");
        summary.put("paidTotal", paid == null ? BigDecimal.ZERO : paid);
        summary.put("paidCount", paymentRepo.countBySiteIdInAndStatus(siteIds, "PAID"));
        summary.put("pendingCount", paymentRepo.countBySiteIdInAndStatus(siteIds, "CREATED"));
        summary.put("refundedTotal", refunded == null ? BigDecimal.ZERO : refunded);
        summary.put("refundedCount", paymentRepo.countBySiteIdInAndStatus(siteIds, "REFUNDED"));
        summary.put("allCount", paymentRepo.countBySiteIdIn(siteIds));

        r.put("summary", summary);
        r.put("total", result.getTotalElements());
        r.put("page", pg);
        r.put("size", sz);
        r.put("status", st);
        r.put("list", list);
        return r;
    }

    /**
     * 对账单列表（只读）
     * GET /merchant/api/app/settlements
     *
     * <p>对账单由平台按 {@code lc_settlement} 出，门店端只读 —— 金额错了走申诉，
     * 不改账单本身。佣金 / 平台费是月度整体乘系数（见 PC /merchant/settlements），
     * 不是逐笔累加，所以这里原样给出每期的四个金额字段，不在 App 端重算。
     *
     * <p>「本月待结」不造数：当前月没有结算单时，头部如实显示最近一期已出的单，
     * 而不是像预览稿那样编一个「¥54,982.60 · 12-03 出单」。平台哪天出单、
     * 出多少，门店端在出单之前根本不知道 —— 显示猜测值比对账更危险。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/settlements")
    public Map<String, Object> settlements() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }

        List<Settlement> list = settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);

        // 汇总：期数、已结算净额合计（PENDING 不进合计，那是「还没到手的数」）
        int paidCount = 0;
        BigDecimal netPaid = BigDecimal.ZERO;
        for (Settlement s : list) {
            if ("PAID".equals(s.getStatus())) {
                paidCount++;
                if (s.getNetAmount() != null) netPaid = netPaid.add(s.getNetAmount());
            }
        }
        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("allCount", list.size());
        summary.put("paidCount", paidCount);
        summary.put("netPaidTotal", netPaid);
        r.put("summary", summary);

        List<Map<String, Object>> rows = new ArrayList<>();
        for (Settlement s : list) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("no", s.getSettlementNo());
            m.put("period", s.getPeriod());
            m.put("status", s.getStatus());
            m.put("orderCount", s.getOrderCount());
            m.put("orderAmount", s.getOrderAmount());        // 订单总金额（实收基数）
            m.put("commissionRate", s.getCommissionRate());  // 29.70 = 29.7%
            m.put("commissionAmount", s.getCommissionAmount());
            m.put("platformFee", s.getPlatformFee());
            m.put("netAmount", s.getNetAmount());
            m.put("remark", s.getRemark());
            m.put("createdBy", s.getCreatedBy());
            m.put("createdAt", s.getCreatedAt() == null ? null : s.getCreatedAt().toString());
            m.put("paidAt", s.getPaidAt() == null ? null : s.getPaidAt().toString());
            rows.add(m);
        }
        r.put("list", rows);
        return r;
    }

    /**
     * 财务概览（只读）
     * GET /merchant/api/app/finance/overview
     *
     * <p>三块数据，三个来源，口径互相独立（页面上分开说，不混成一个数）：
     * <ul>
     *   <li>{@code today}：今日实收，来自 {@code lc_payment_record}（收款流水同源），
     *       按平台分渠道 + 退款单列。CREATED 不进实收 —— 它是「已发起未支付」。</li>
     *   <li>{@code month}：本月收入结构（镜架 / 镜片 / 服务 / 其他），来自
     *       {@code lc_spectacle_order} 的三个组件字段。状态口径与 PC 工作台
     *       「今日营收」一致（PAID / COMPLETED / SHIPPED）；总额与三项之差归「其他」，
     *       不硬塞进三类（生产上差额来自组件为 NULL 的盲盒单 / 测试单）。</li>
     *   <li>{@code pending}：已发起未支付的收款笔数（全时段，不是今日）——
     *       预览稿这里写「对账差异 1 笔」，但 App 端还没有对账数据源，编差异比留空更糟。</li>
     * </ul>
     *
     * <p>空数据如实返回零值 / 空列表：今日没有收款是事实，不是查询失败。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/finance/overview")
    public Map<String, Object> financeOverview() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        List<Long> siteIds = siteIdsOf(storeId);

        LocalDate today = LocalDate.now();
        LocalDateTime dayStart = today.atStartOfDay();
        LocalDateTime monthStart = today.withDayOfMonth(1).atStartOfDay();

        // ---- 今日实收（lc_payment_record，按平台 × 状态聚合）----
        List<Object[]> rows = paymentRepo.aggregateSinceByPlatform(siteIds, dayStart);
        Map<String, BigDecimal> byChannel = new TreeMap<>();
        BigDecimal todayPaid = BigDecimal.ZERO;
        BigDecimal todayRefunded = BigDecimal.ZERO;
        long todayPaidCount = 0;
        long todayRefundedCount = 0;
        for (Object[] row : rows) {
            String platform = row[0] == null ? "OTHER" : String.valueOf(row[0]);
            String status = row[1] == null ? "" : String.valueOf(row[1]);
            BigDecimal amt = toBigDecimal(row[3]);
            if ("PAID".equals(status)) {
                todayPaid = todayPaid.add(amt);
                todayPaidCount += ((Number) row[2]).longValue();
                byChannel.put(platform, amt);
            } else if ("REFUNDED".equals(status)) {
                todayRefunded = todayRefunded.add(amt);
                todayRefundedCount += ((Number) row[2]).longValue();
            }
            // CREATED 不进实收也不单列 —— 「今日待支付」对店长决策没有增量信息
        }

        Map<String, Object> todayBlock = new LinkedHashMap<>();
        todayBlock.put("date", today.toString());
        todayBlock.put("paid", todayPaid);
        todayBlock.put("paidCount", todayPaidCount);
        todayBlock.put("refunded", todayRefunded);
        todayBlock.put("refundedCount", todayRefundedCount);
        todayBlock.put("byChannel", byChannel);

        // ---- 本月收入结构（lc_spectacle_order 组件聚合）----
        List<Object[]> monthRows = orderRepo.aggregateRevenueStructure(storeId, monthStart);
        long orderCount = 0;
        BigDecimal frame = BigDecimal.ZERO, lens = BigDecimal.ZERO,
                service = BigDecimal.ZERO, total = BigDecimal.ZERO;
        if (!monthRows.isEmpty() && monthRows.get(0) != null) {
            Object[] m = monthRows.get(0);
            orderCount = ((Number) m[0]).longValue();
            frame = toBigDecimal(m[1]);
            lens = toBigDecimal(m[2]);
            service = toBigDecimal(m[3]);
            total = toBigDecimal(m[4]);
        }
        // 其他 = 总额 - 三项之和。生产上是正数（盲盒单/测试单组件为 NULL）；
        // 理论上优惠会让它变负，负数原样下发、前端不渲染「其他」行（占比无意义）。
        BigDecimal other = total.subtract(frame).subtract(lens).subtract(service);

        Map<String, Object> monthBlock = new LinkedHashMap<>();
        monthBlock.put("ym", today.withDayOfMonth(1).toString().substring(0, 7));
        monthBlock.put("orderCount", orderCount);
        monthBlock.put("frame", frame);
        monthBlock.put("lens", lens);
        monthBlock.put("service", service);
        monthBlock.put("other", other);
        monthBlock.put("total", total);

        // ---- 待处理：已发起未支付（全时段）----
        Map<String, Object> pendingBlock = new LinkedHashMap<>();
        pendingBlock.put("createdCount", paymentRepo.countBySiteIdInAndStatus(siteIds, "CREATED"));

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("today", todayBlock);
        r.put("month", monthBlock);
        r.put("pending", pendingBlock);
        return r;
    }

    /**
     * 财务对账（只读，系统侧）
     * GET /merchant/api/app/finance/recon
     *
     * <p>口径与 PC {@code /merchant/reconciliation} 一致，不另起一套：
     * <ul>
     *   <li>收款侧：{@code lc_payment_record} 全时段 PAID（笔数 / 金额 / 按平台分桶）。</li>
     *   <li>退款侧：{@code lc_store_refund} <b>全部状态</b>求和 —— 这是「申请口径」，
     *       SUBMITTED（未审核）也计入，页面必须写明，否则店长会把未审的退款当已退的钱。</li>
     *   <li>净收 = 收款 − 退款申请。</li>
     * </ul>
     *
     * <p>预览稿这屏是「系统 vs 平台账单逐笔比差异 + 标记已核」，两样都没有数据源：
     * 平台账单不在库里（T+1 且未接入），「标记已核」连 PC 端接口都没有。
     * **不造差异**：平台侧那半边整块不出现，页脚写明逐笔比对去电脑端。
     * 退款申请列表（状态 / 类型 / 原因）是这屏的真实增量 —— 店长要跟的活。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/finance/recon")
    public Map<String, Object> financeRecon() {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        List<Long> siteIds = siteIdsOf(storeId);

        // ---- 收款侧（全时段 PAID）----
        BigDecimal paidTotal = paymentRepo.sumAmountBySiteIdInAndStatus(siteIds, "PAID");
        if (paidTotal == null) paidTotal = BigDecimal.ZERO;
        long paidCount = paymentRepo.countBySiteIdInAndStatus(siteIds, "PAID");

        Map<String, Object> byChannel = new TreeMap<>();
        for (Object[] row : paymentRepo.aggregatePaidByPlatform(siteIds)) {
            byChannel.put(row[0] == null ? "OTHER" : String.valueOf(row[0]),
                    toBigDecimal(row[2]));
        }

        // ---- 退款侧（lc_store_refund，全部状态 = 申请口径）----
        List<StoreRefund> refunds = refundRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        BigDecimal refundTotal = BigDecimal.ZERO;
        int approvedOrCompleted = 0;
        for (StoreRefund r : refunds) {
            if (r.getRefundAmount() != null) refundTotal = refundTotal.add(r.getRefundAmount());
            String st = r.getStatus();
            if ("COMPLETED".equals(st) || "APPROVED".equals(st)) approvedOrCompleted++;
        }

        // ---- 退款申请列表（近 50 条，orderNo 反查订单）----
        Map<Long, SpectacleOrder> orderMap = new HashMap<>();
        List<Long> orderIds = new ArrayList<>();
        for (StoreRefund r : refunds) {
            if (r.getOrderId() != null) orderIds.add(r.getOrderId());
        }
        if (!orderIds.isEmpty()) {
            for (SpectacleOrder o : orderRepo.findAllById(orderIds)) orderMap.put(o.getId(), o);
        }
        List<Map<String, Object>> rows = new ArrayList<>();
        int cap = Math.min(refunds.size(), 50);
        for (int i = 0; i < cap; i++) {
            StoreRefund r = refunds.get(i);
            Map<String, Object> m = new LinkedHashMap<>();
            SpectacleOrder o = r.getOrderId() == null ? null : orderMap.get(r.getOrderId());
            m.put("orderNo", o == null ? null : o.getOrderNo());
            m.put("customer", r.getCustomerName() != null ? r.getCustomerName()
                    : (o == null ? null : o.getConsumerName()));
            m.put("phone", maskPhone(r.getCustomerPhone() != null ? r.getCustomerPhone()
                    : (o == null ? null : o.getConsumerPhone())));
            m.put("type", r.getRefundType());            // RETURN / EXCHANGE / REFUND
            m.put("afterSaleType", r.getAfterSaleType()); // 自由文本（生产有「常规售后」）
            m.put("amount", r.getRefundAmount());
            m.put("status", r.getStatus());              // SUBMITTED/APPROVED/COMPLETED/RETURN_SHIPPED...
            m.put("reason", r.getReason());
            m.put("at", r.getCreatedAt() == null ? null : r.getCreatedAt().toString());
            rows.add(m);
        }

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("paidCount", paidCount);
        summary.put("paidTotal", paidTotal);
        summary.put("refundCount", refunds.size());
        summary.put("refundTotal", refundTotal);
        summary.put("refundDoneCount", approvedOrCompleted);  // 已审/已完成，未审 = refundCount - done
        summary.put("netTotal", paidTotal.subtract(refundTotal));
        summary.put("byChannel", byChannel);

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("summary", summary);
        r.put("refunds", rows);
        return r;
    }

    /**
     * 营收明细（只读）
     * GET /merchant/api/app/finance/revenue?source=ALL|PAY|REFUND&amp;page=1&amp;size=30
     *
     * <p>三处口径逐条说明（写死在代码里，免得下一个人又去猜）：
     * <ul>
     *   <li><b>来源只有两类是真的</b>：收款（{@code lc_payment_record} PAID）与退款
     *       （{@code lc_store_refund}，全部状态 = 申请口径，与 {@code /finance/recon} 一致）。
     *       预览稿里的「会员储值」<b>不上屏</b>：{@code lc_member_wallet} / {@code lc_wallet_transaction}
     *       生产均为 0 行，挂上去只能拿 0 或假数冒充。</li>
     *   <li><b>归期按「实际发生时间」</b>：收款取 {@code paid_at}，为空才退回 {@code created_at}
     *       —— 本项目已定论 {@code pay_time} 不可作归期依据，这里用的是支付记录自己的字段。</li>
     *   <li><b>REFUNDED 的收款记录不进营收</b>：收款侧只算 PAID；退款是另一张表的独立事件，
     *       两者相加/相减都在 SQL 里做，不在前端拼。</li>
     * </ul>
     *
     * <p>返回 {@code summary} 是「全店累计 + 今日」双口径（不受分页影响），{@code list} 是当前页。
     * 列表用 UNION ALL 在库里分页，**显式 ORDER BY**（坑 #231：不写排序的 LIMIT 会重复/漏条）。
     */
    @RequireAppRole(RequireAppRole.Level.MANAGER)
    @GetMapping("/finance/revenue")
    public Map<String, Object> revenue(@RequestParam(required = false) String source,
                                       @RequestParam(defaultValue = "1") int page,
                                       @RequestParam(defaultValue = "30") int size) {
        Long storeId = MerchantAppContext.currentStoreId();
        if (storeId == null) {
            throw new IllegalStateException("未登录或门店信息缺失");
        }
        List<Long> siteIds = siteIdsOf(storeId);
        String src = (source == null || source.isBlank() || "ALL".equalsIgnoreCase(source))
                ? "ALL" : source.trim().toUpperCase();
        if (!"ALL".equals(src) && !"PAY".equals(src) && !"REFUND".equals(src)) {
            throw new IllegalArgumentException("source 只支持 ALL / PAY / REFUND");
        }
        int sz = Math.max(1, Math.min(size, 50));
        int pg = Math.max(1, page);
        String inSites = joinIds(siteIds);

        // ---- 汇总（全店累计 + 今日，与分页/来源筛选无关）----
        Map<String, Object> s = new LinkedHashMap<>();
        Map<String, Object> paid = jdbc.queryForMap(
                "SELECT IFNULL(SUM(amount),0) AS amt, COUNT(*) AS c,"
                        + " MAX(IFNULL(paid_at, created_at)) AS lastAt"
                        + " FROM lc_payment_record WHERE site_id IN (" + inSites + ") AND status = 'PAID'");
        Map<String, Object> paidToday = jdbc.queryForMap(
                "SELECT IFNULL(SUM(amount),0) AS amt, COUNT(*) AS c FROM lc_payment_record"
                        + " WHERE site_id IN (" + inSites + ") AND status = 'PAID'"
                        + " AND IFNULL(paid_at, created_at) >= CURDATE()");
        Map<String, Object> refund = jdbc.queryForMap(
                "SELECT IFNULL(SUM(refund_amount),0) AS amt, COUNT(*) AS c FROM lc_store_refund"
                        + " WHERE store_id = ?", storeId);
        Map<String, Object> refundToday = jdbc.queryForMap(
                "SELECT IFNULL(SUM(refund_amount),0) AS amt, COUNT(*) AS c FROM lc_store_refund"
                        + " WHERE store_id = ? AND created_at >= CURDATE()", storeId);
        s.put("paidTotal", paid.get("amt"));
        s.put("paidCount", paid.get("c"));
        s.put("latestPaidAt", paid.get("lastAt") == null ? null : String.valueOf(paid.get("lastAt")));
        s.put("todayPaidTotal", paidToday.get("amt"));
        s.put("todayPaidCount", paidToday.get("c"));
        s.put("refundTotal", refund.get("amt"));
        s.put("refundCount", refund.get("c"));
        s.put("todayRefundTotal", refundToday.get("amt"));
        s.put("todayRefundCount", refundToday.get("c"));
        // 今日净收：收款 − 退款，两边都是「今日真实发生」，不是估算
        s.put("todayNetTotal", new BigDecimal(String.valueOf(paidToday.get("amt")))
                .subtract(new BigDecimal(String.valueOf(refundToday.get("amt")))));

        // ---- 当日实收的下钻：按支付方式拆（钱从哪来，一眼看清）----
        Map<String, Object> byPlatform = new LinkedHashMap<>();
        for (Map<String, Object> row : jdbc.queryForList(
                "SELECT platform, IFNULL(SUM(amount),0) AS amt, COUNT(*) AS c FROM lc_payment_record"
                        + " WHERE site_id IN (" + inSites + ") AND status = 'PAID'"
                        + " AND IFNULL(paid_at, created_at) >= CURDATE() GROUP BY platform")) {
            Map<String, Object> one = new LinkedHashMap<>();
            one.put("amount", row.get("amt"));
            one.put("count", row.get("c"));
            byPlatform.put(String.valueOf(row.get("platform")), one);
        }
        s.put("todayByPlatform", byPlatform);

        // ---- 明细：UNION ALL 后分页 ----
        String paySql = "SELECT 'PAY' AS kind, p.id AS rid, p.amount AS amount, p.status AS status,"
                + " p.platform AS platform, p.out_trade_no AS no, p.description AS descr,"
                + " IFNULL(p.paid_at, p.created_at) AS at, o.order_no AS orderNo,"
                + " o.consumer_name AS customer, o.consumer_phone AS phone,"
                + " IFNULL(NULLIF(TRIM(o.consumer_phone), ''), 'NOPHONE') AS cid"
                + " FROM lc_payment_record p LEFT JOIN lc_spectacle_order o ON o.id = p.order_id"
                + " WHERE p.site_id IN (" + inSites + ") AND p.status = 'PAID'";
        String refundSql = "SELECT 'REFUND' AS kind, r.id AS rid, r.refund_amount AS amount, r.status AS status,"
                + " r.platform AS platform, NULL AS no, r.reason AS descr,"
                + " r.created_at AS at, o.order_no AS orderNo,"
                + " r.customer_name AS customer, r.customer_phone AS phone,"
                + " IFNULL(NULLIF(TRIM(r.customer_phone), ''),"
                + "   IFNULL(NULLIF(TRIM(o.consumer_phone), ''), 'NOPHONE')) AS cid"
                + " FROM lc_store_refund r LEFT JOIN lc_spectacle_order o ON o.id = r.order_id"
                + " WHERE r.store_id = " + storeId;
        String union;
        if ("PAY".equals(src)) union = paySql;
        else if ("REFUND".equals(src)) union = refundSql;
        else union = paySql + " UNION ALL " + refundSql;

        Long total = jdbc.queryForObject("SELECT COUNT(*) FROM (" + union + ") t", Long.class);
        List<Map<String, Object>> rows = jdbc.queryForList(
                "SELECT * FROM (" + union + ") t ORDER BY t.at DESC, t.kind ASC, t.rid DESC"
                        + " LIMIT " + sz + " OFFSET " + ((pg - 1) * sz));

        List<Map<String, Object>> list = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("kind", row.get("kind"));                    // PAY / REFUND
            m.put("id", row.get("rid"));
            m.put("amount", row.get("amount"));
            m.put("status", row.get("status"));
            m.put("platform", row.get("platform"));
            m.put("no", row.get("no"));
            m.put("desc", row.get("descr"));
            m.put("at", row.get("at") == null ? null : String.valueOf(row.get("at")));
            m.put("orderNo", row.get("orderNo"));
            m.put("customer", row.get("customer"));
            m.put("phone", maskPhone(row.get("phone") == null ? null : String.valueOf(row.get("phone"))));
            // cid：顾客归因键（手机号原文），只用于「点一行看这位顾客」跳转，
            // 展示层一律用上面的 phone（已脱敏）。无手机号的单给 NOPHONE 哨兵，
            // 与 MerchantAppCustomerController 的桶名保持一致。
            m.put("cid", row.get("cid") == null ? "NOPHONE" : String.valueOf(row.get("cid")));
            list.add(m);
        }

        Map<String, Object> r = new LinkedHashMap<>();
        r.put("success", true);
        r.put("source", src);
        r.put("summary", s);
        r.put("total", total == null ? 0 : total);
        r.put("page", pg);
        r.put("size", sz);
        r.put("list", list);
        return r;
    }

    /** 门店对应的站点 id 拼成 SQL IN 列表（全部由 Long 转出，无注入面） */
    private String joinIds(List<Long> ids) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < ids.size(); i++) {
            if (i > 0) sb.append(',');
            sb.append(ids.get(i).longValue());
        }
        return sb.length() == 0 ? "-1" : sb.toString();
    }

    /**
     * 本店对应的站点集合。
     *
     * <p>{@code lc_site.store_id} 是门店与站点的关联（1:N）。生产上 site 1 → store 1、
     * site 2/3 的 store_id=0（独立站点）。PC 的消费流水直接拿 storeId 当 siteId 用，
     * 在当前数据下结果一样；这里按关联关系查，门店多开一个站点时不用改代码。
     *
     * <p>关联一个都没有时退回 {@code [storeId]}：与 PC 端行为一致，
     * 而不是把页面变成空白 —— 空白会被误读成「这家店没有收款」。
     */
    private List<Long> siteIdsOf(Long storeId) {
        List<Site> sites = siteRepo.findByStoreId(storeId);
        List<Long> ids = new ArrayList<>();
        for (Site s : sites) {
            if (s.getId() != null) ids.add(s.getId());
        }
        if (ids.isEmpty()) ids.add(storeId);
        return ids;
    }

    /** 手机号脱敏：后端就不下发完整号码，别指望前端记得遮 */
    private String maskPhone(String phone) {
        if (phone == null || phone.isBlank()) return null;
        String s = phone.trim();
        if (s.length() < 7) return s;
        return s.substring(0, 3) + "****" + s.substring(s.length() - 4);
    }

    /**
     * JPQL 聚合的 sum 结果类型由 Hibernate 决定（BigDecimal 或 Long），
     * 统一按 Number 转 BigDecimal，不依赖具体实现。
     */
    private BigDecimal toBigDecimal(Object v) {
        if (v == null) return BigDecimal.ZERO;
        if (v instanceof BigDecimal) return (BigDecimal) v;
        return new BigDecimal(((Number) v).toString());
    }
}
