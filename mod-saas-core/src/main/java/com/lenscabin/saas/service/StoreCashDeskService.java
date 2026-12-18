package com.lenscabin.saas.service;

import com.lenscabin.common.entity.Prescription;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreDailySettlement;
import com.lenscabin.common.entity.StoreHandover;
import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.entity.SysLog;
import com.lenscabin.common.repository.PrescriptionRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreDailySettlementRepository;
import com.lenscabin.common.repository.StoreHandoverRepository;
import com.lenscabin.common.repository.StoreMemberRepository;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.common.repository.SysLogRepository;
import lombok.Data;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 门店收银台：交接班与日结。
 * 两处共用同一套汇总口径，且与数据报表（StoreReportService）保持一致：
 * <ul>
 *   <li>订单：本店配镜单，已支付且未取消，按支付时间归属区间，金额取实付金额（无实付记录时取订单金额）</li>
 *   <li>退款：本店退款单，状态为已通过/已完成，按创建时间归属区间</li>
 *   <li>净收 = 实收合计 - 退款</li>
 * </ul>
 */
@Service
public class StoreCashDeskService {

    public static final String PAY_CASH = "CASH";
    public static final String PAY_WECHAT = "WECHAT";
    public static final String PAY_ALIPAY = "ALIPAY";
    public static final String PAY_OTHER = "OTHER";

    private static final DateTimeFormatter TS = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");
    private static final DateTimeFormatter NO = DateTimeFormatter.ofPattern("yyyyMMddHHmmss");

    private final SpectacleOrderRepository orderRepo;
    private final StoreRefundRepository refundRepo;
    private final PrescriptionRepository prescriptionRepo;
    private final StoreMemberRepository memberRepo;
    private final StoreHandoverRepository handoverRepo;
    private final StoreDailySettlementRepository settlementRepo;
    private final SysLogRepository sysLogRepo;

    public StoreCashDeskService(SpectacleOrderRepository orderRepo,
                                StoreRefundRepository refundRepo,
                                PrescriptionRepository prescriptionRepo,
                                StoreMemberRepository memberRepo,
                                StoreHandoverRepository handoverRepo,
                                StoreDailySettlementRepository settlementRepo,
                                SysLogRepository sysLogRepo) {
        this.orderRepo = orderRepo;
        this.refundRepo = refundRepo;
        this.prescriptionRepo = prescriptionRepo;
        this.memberRepo = memberRepo;
        this.handoverRepo = handoverRepo;
        this.settlementRepo = settlementRepo;
        this.sysLogRepo = sysLogRepo;
    }

    /** 一个时间区间内的收款汇总，附带逐单明细 */
    @Data
    public static class Summary {
        private LocalDateTime start;
        private LocalDateTime end;
        private int orderCount;
        private BigDecimal totalAmount = BigDecimal.ZERO;
        private BigDecimal actualReceived = BigDecimal.ZERO;
        private BigDecimal cashAmount = BigDecimal.ZERO;
        private BigDecimal wechatAmount = BigDecimal.ZERO;
        private BigDecimal alipayAmount = BigDecimal.ZERO;
        private BigDecimal otherAmount = BigDecimal.ZERO;
        private int refundCount;
        private BigDecimal refundAmount = BigDecimal.ZERO;
        private BigDecimal netRevenue = BigDecimal.ZERO;
        private int prescriptionCount;
        private int frameCount;
        private int lensCount;
        private int newMemberCount;
        private List<Map<String, Object>> orders = new ArrayList<>();
        private List<Map<String, Object>> refunds = new ArrayList<>();
    }

    // ───────────────────────── 汇总口径 ─────────────────────────

    public Summary summarize(Long storeId, LocalDateTime start, LocalDateTime end) {
        Summary s = new Summary();
        s.setStart(start);
        s.setEnd(end);

        List<SpectacleOrder> orders = new ArrayList<>(orderRepo.findByStoreIdAndPayTimeBetween(storeId, start, end));
        orders.sort(Comparator.comparing(SpectacleOrder::getPayTime));
        for (SpectacleOrder o : orders) {
            if ("CANCELLED".equals(o.getStatus())) continue;
            BigDecimal received = amountOf(o);
            s.setOrderCount(s.getOrderCount() + 1);
            s.setTotalAmount(s.getTotalAmount().add(nz(o.getTotalAmount())));
            s.setActualReceived(s.getActualReceived().add(received));
            String pay = payMethodOf(o);
            switch (pay) {
                case PAY_CASH -> s.setCashAmount(s.getCashAmount().add(received));
                case PAY_WECHAT -> s.setWechatAmount(s.getWechatAmount().add(received));
                case PAY_ALIPAY -> s.setAlipayAmount(s.getAlipayAmount().add(received));
                default -> s.setOtherAmount(s.getOtherAmount().add(received));
            }
            if (o.getFrameId() != null) s.setFrameCount(s.getFrameCount() + 1);
            if (o.getLensId() != null) s.setLensCount(s.getLensCount() + 1);

            Map<String, Object> line = new LinkedHashMap<>();
            line.put("orderId", o.getId());
            line.put("orderNo", o.getOrderNo());
            line.put("consumerName", o.getConsumerName());
            line.put("frameName", o.getFrameName());
            line.put("lensName", o.getLensName());
            line.put("amount", received);
            line.put("payMethod", pay);
            line.put("payTime", fmt(o.getPayTime()));
            s.getOrders().add(line);
        }

        for (StoreRefund r : refundRepo.findByStoreIdAndCreatedAtBetween(storeId, start, end)) {
            if (!"APPROVED".equals(r.getStatus()) && !"COMPLETED".equals(r.getStatus())) continue;
            if (r.getRefundAmount() == null) continue;
            s.setRefundCount(s.getRefundCount() + 1);
            s.setRefundAmount(s.getRefundAmount().add(r.getRefundAmount()));

            Map<String, Object> line = new LinkedHashMap<>();
            line.put("refundId", r.getId());
            line.put("orderNo", orderNoOf(r.getOrderId()));
            line.put("consumerName", r.getCustomerName() != null ? r.getCustomerName()
                    : consumerNameOf(r.getOrderId()));
            line.put("amount", r.getRefundAmount());
            line.put("reason", r.getReason());
            line.put("status", r.getStatus());
            line.put("updatedAt", fmt(r.getUpdatedAt() != null ? r.getUpdatedAt() : r.getCreatedAt()));
            s.getRefunds().add(line);
        }

        s.setNetRevenue(s.getActualReceived().subtract(s.getRefundAmount()));

        for (Prescription p : prescriptionRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            if (p.getCreatedAt() != null && !p.getCreatedAt().isBefore(start) && p.getCreatedAt().isBefore(end)) {
                s.setPrescriptionCount(s.getPrescriptionCount() + 1);
            }
        }
        s.setNewMemberCount((int) memberRepo.countByStoreIdAndCreatedAtBetween(storeId, start, end));
        return s;
    }

    /** 支付方式归一：现金 / 微信 / 支付宝 / 其他 */
    public static String payMethodOf(SpectacleOrder o) {
        String m = o.getPaymentMethod();
        if (m == null || m.isBlank()) return PAY_OTHER;
        String u = m.trim().toUpperCase();
        if (u.contains("CASH") || u.contains("现金")) return PAY_CASH;
        if (u.contains("WECHAT") || u.contains("WX") || u.contains("微信")) return PAY_WECHAT;
        if (u.contains("ALIPAY") || u.contains("支付宝")) return PAY_ALIPAY;
        return PAY_OTHER;
    }

    public static String payMethodName(String pay) {
        if (pay == null) return "其他";
        return switch (pay) {
            case PAY_CASH -> "现金";
            case PAY_WECHAT -> "微信";
            case PAY_ALIPAY -> "支付宝";
            default -> "其他";
        };
    }

    private static BigDecimal amountOf(SpectacleOrder o) {
        if (o.getActualPayAmount() != null) return o.getActualPayAmount();
        if (o.getTotalAmount() != null) return o.getTotalAmount();
        return BigDecimal.ZERO;
    }

    private static BigDecimal nz(BigDecimal v) {
        return v != null ? v : BigDecimal.ZERO;
    }

    private String orderNoOf(Long orderId) {
        if (orderId == null) return null;
        return orderRepo.findById(orderId).map(SpectacleOrder::getOrderNo).orElse(null);
    }

    private String consumerNameOf(Long orderId) {
        if (orderId == null) return null;
        return orderRepo.findById(orderId).map(SpectacleOrder::getConsumerName).orElse(null);
    }

    public static String fmt(LocalDateTime t) {
        return t == null ? null : t.format(TS);
    }

    // ───────────────────────── 交接班 ─────────────────────────

    /** 当班开始时间：上一张有效交接单的交班时间；没有交接记录时，取本店最早一张订单的创建时间 */
    public LocalDateTime currentShiftStart(Long storeId) {
        LocalDateTime last = handoverRepo
                .findFirstByStoreIdAndStatusNotOrderByShiftEndDesc(storeId, StoreHandover.STATUS_REJECTED)
                .map(StoreHandover::getShiftEnd).orElse(null);
        if (last != null) return last;
        return orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId).stream()
                .map(SpectacleOrder::getCreatedAt)
                .filter(t -> t != null)
                .min(Comparator.naturalOrder())
                .orElse(LocalDate.now().atStartOfDay());
    }

    public StoreHandover openHandover(Long storeId) {
        return handoverRepo.findFirstByStoreIdAndStatusOrderByCreatedAtDesc(storeId, StoreHandover.STATUS_OPEN)
                .orElse(null);
    }

    public List<StoreHandover> listHandovers(Long storeId) {
        return handoverRepo.findTop100ByStoreIdOrderByIdDesc(storeId);
    }

    public StoreHandover getHandover(Long storeId, Long id) {
        return handoverRepo.findByIdAndStoreId(id, storeId).orElse(null);
    }

    /** 交班：把当前班次的收款汇总固化为一张待接班的交接单 */
    @Transactional
    public StoreHandover submitHandover(Long storeId, SessionUser staff, String note) {
        if (openHandover(storeId) != null) {
            throw new IllegalStateException("已有一张交接单等待接班确认，请先完成接班或驳回");
        }
        LocalDateTime now = LocalDateTime.now();
        Summary s = summarize(storeId, currentShiftStart(storeId), now);

        StoreHandover h = new StoreHandover();
        h.setStoreId(storeId);
        h.setHandoverNo("HO" + now.format(NO));
        h.setHandoverStaffId(staff != null ? staff.getUserId() : null);
        h.setHandoverStaffName(staffName(staff));
        h.setShiftStart(s.getStart());
        h.setShiftEnd(now);
        applySummary(h, s);
        h.setHandoverNote(note != null && !note.isBlank() ? note.trim() : null);
        h.setStatus(StoreHandover.STATUS_OPEN);
        return handoverRepo.save(h);
    }

    /** 接班：清点现金并确认。同一人确认时记录 selfConfirmed，便于事后核对 */
    @Transactional
    public StoreHandover confirmHandover(Long storeId, Long id, SessionUser staff, BigDecimal cashCounted) {
        StoreHandover h = requireHandover(storeId, id);
        if (!StoreHandover.STATUS_OPEN.equals(h.getStatus())) {
            throw new IllegalStateException("该交接单已处理，当前状态为「" + statusName(h.getStatus()) + "」");
        }
        boolean self = staff != null && h.getHandoverStaffId() != null
                && h.getHandoverStaffId().equals(staff.getUserId());
        h.setTakeoverStaffId(staff != null ? staff.getUserId() : null);
        h.setTakeoverStaffName(staffName(staff));
        h.setSelfConfirmed(self ? 1 : 0);
        h.setCashCounted(cashCounted);
        if (cashCounted != null) {
            h.setCashDifference(cashCounted.subtract(nz(h.getCashAmount())));
        }
        h.setStatus(StoreHandover.STATUS_CONFIRMED);
        h.setConfirmedAt(LocalDateTime.now());
        return handoverRepo.save(h);
    }

    /** 驳回：交班人需重新交班，本班订单会并入下一张交接单 */
    @Transactional
    public StoreHandover rejectHandover(Long storeId, Long id, SessionUser staff, String reason) {
        StoreHandover h = requireHandover(storeId, id);
        if (!StoreHandover.STATUS_OPEN.equals(h.getStatus())) {
            throw new IllegalStateException("该交接单已处理，当前状态为「" + statusName(h.getStatus()) + "」");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("请填写驳回原因");
        }
        h.setStatus(StoreHandover.STATUS_REJECTED);
        h.setRejectReason(reason.trim());
        h.setTakeoverStaffId(staff != null ? staff.getUserId() : null);
        h.setTakeoverStaffName(staffName(staff));
        return handoverRepo.save(h);
    }

    private StoreHandover requireHandover(Long storeId, Long id) {
        StoreHandover h = getHandover(storeId, id);
        if (h == null) throw new IllegalArgumentException("交接单不存在或不属于当前门店");
        return h;
    }

    public static String statusName(String status) {
        if (status == null) return "—";
        return switch (status) {
            case StoreHandover.STATUS_OPEN -> "待接班确认";
            case StoreHandover.STATUS_CONFIRMED -> "已接班";
            case StoreHandover.STATUS_REJECTED -> "已驳回";
            default -> status;
        };
    }

    // ───────────────────────── 日结 ─────────────────────────

    public List<StoreDailySettlement> listSettlements(Long storeId) {
        return settlementRepo.findTop100ByStoreIdOrderByIdDesc(storeId);
    }

    public StoreDailySettlement getSettlement(Long storeId, Long id) {
        return settlementRepo.findByIdAndStoreId(id, storeId).orElse(null);
    }

    public StoreDailySettlement findSettlement(Long storeId, LocalDate date) {
        return settlementRepo.findByStoreIdAndSettleDate(storeId, date).orElse(null);
    }

    /** 生成或重算某日日结单；已锁定的日期不允许重算 */
    @Transactional
    public StoreDailySettlement generateSettlement(Long storeId, LocalDate date) {
        StoreDailySettlement existing = findSettlement(storeId, date);
        if (existing != null && StoreDailySettlement.STATUS_LOCKED.equals(existing.getStatus())) {
            throw new IllegalStateException(date + " 的日结单已锁定，需店长解锁后才能重算");
        }
        LocalDateTime start = date.atStartOfDay();
        LocalDateTime end = date.plusDays(1).atStartOfDay();
        Summary s = summarize(storeId, start, end);

        StoreDailySettlement d = existing != null ? existing : new StoreDailySettlement();
        d.setStoreId(storeId);
        d.setSettleDate(date);
        d.setSettleNo("DS" + date.format(DateTimeFormatter.BASIC_ISO_DATE));
        d.setOrderCount(s.getOrderCount());
        d.setTotalAmount(s.getTotalAmount());
        d.setActualReceived(s.getActualReceived());
        d.setRefundCount(s.getRefundCount());
        d.setRefundAmount(s.getRefundAmount());
        d.setNetRevenue(s.getNetRevenue());
        d.setCashAmount(s.getCashAmount());
        d.setWechatAmount(s.getWechatAmount());
        d.setAlipayAmount(s.getAlipayAmount());
        d.setOtherAmount(s.getOtherAmount());
        d.setPrescriptionCount(s.getPrescriptionCount());
        d.setFrameCount(s.getFrameCount());
        d.setLensCount(s.getLensCount());
        d.setNewMemberCount(s.getNewMemberCount());
        d.setHandoverCount((int) handoverRepo.countByStoreIdAndStatusAndCreatedAtBetween(
                storeId, StoreHandover.STATUS_CONFIRMED, start, end));
        d.setCreatedBy("MANUAL");
        d.setUpdatedAt(LocalDateTime.now());
        return settlementRepo.save(d);
    }

    @Transactional
    public StoreDailySettlement lockSettlement(Long storeId, Long id, SessionUser staff) {
        StoreDailySettlement d = requireSettlement(storeId, id);
        if (StoreDailySettlement.STATUS_LOCKED.equals(d.getStatus())) {
            throw new IllegalStateException("该日结单已锁定");
        }
        d.setStatus(StoreDailySettlement.STATUS_LOCKED);
        d.setLockedBy(staff != null ? staff.getUserId() : null);
        d.setLockedByName(staffName(staff));
        d.setLockedAt(LocalDateTime.now());
        d.setUpdatedAt(LocalDateTime.now());
        StoreDailySettlement saved = settlementRepo.save(d);
        audit(staff, "锁定日结单", d.getSettleDate() + " " + saved.getSettleNo() + "，净收 " + saved.getNetRevenue());
        return saved;
    }

    @Transactional
    public StoreDailySettlement unlockSettlement(Long storeId, Long id, SessionUser staff, String reason) {
        StoreDailySettlement d = requireSettlement(storeId, id);
        if (!StoreDailySettlement.STATUS_LOCKED.equals(d.getStatus())) {
            throw new IllegalStateException("该日结单尚未锁定，无需解锁");
        }
        if (reason == null || reason.isBlank()) {
            throw new IllegalArgumentException("请填写解锁原因");
        }
        d.setStatus(StoreDailySettlement.STATUS_DRAFT);
        d.setUnlockReason(reason.trim());
        d.setUnlockedBy(staffName(staff));
        d.setUnlockedAt(LocalDateTime.now());
        d.setUpdatedAt(LocalDateTime.now());
        StoreDailySettlement saved = settlementRepo.save(d);
        audit(staff, "解锁日结单", d.getSettleDate() + " " + saved.getSettleNo() + "，原因：" + reason.trim());
        return saved;
    }

    /** 日结锁定/解锁写入操作日志，供事后审计 */
    private void audit(SessionUser staff, String operation, String detail) {
        try {
            SysLog log = new SysLog();
            log.setUsername(staff != null ? staff.getUsername() : "anonymous");
            log.setModule("SETTLEMENT");
            log.setOperation(operation);
            log.setDetail(detail);
            log.setCreatedAt(LocalDateTime.now());
            sysLogRepo.save(log);
        } catch (Exception e) {
            // 审计日志失败不阻断业务
        }
    }

    private StoreDailySettlement requireSettlement(Long storeId, Long id) {
        StoreDailySettlement d = getSettlement(storeId, id);
        if (d == null) throw new IllegalArgumentException("日结单不存在或不属于当前门店");
        return d;
    }

    public static String settlementStatusName(String status) {
        if (StoreDailySettlement.STATUS_LOCKED.equals(status)) return "已锁定";
        if (StoreDailySettlement.STATUS_DRAFT.equals(status)) return "草稿";
        return status == null ? "—" : status;
    }

    private static void applySummary(StoreHandover h, Summary s) {
        h.setOrderCount(s.getOrderCount());
        h.setTotalRevenue(s.getActualReceived());
        h.setCashAmount(s.getCashAmount());
        h.setWechatAmount(s.getWechatAmount());
        h.setAlipayAmount(s.getAlipayAmount());
        h.setOtherAmount(s.getOtherAmount());
        h.setRefundCount(s.getRefundCount());
        h.setRefundAmount(s.getRefundAmount());
        h.setNetRevenue(s.getNetRevenue());
        h.setPrescriptionCount(s.getPrescriptionCount());
        h.setFrameCount(s.getFrameCount());
        h.setLensCount(s.getLensCount());
        h.setNewMemberCount(s.getNewMemberCount());
    }

    public static String staffName(SessionUser u) {
        if (u == null) return "";
        if (u.getRealName() != null && !u.getRealName().isBlank()) return u.getRealName();
        return u.getUsername() != null ? u.getUsername() : "";
    }
}
