package com.lenscabin.saas.service;

import com.lenscabin.common.entity.MerchantBill;
import com.lenscabin.common.entity.MerchantInvoice;
import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.repository.MerchantBillRepository;
import com.lenscabin.common.repository.MerchantInvoiceRepository;
import com.lenscabin.common.repository.FactoryRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicLong;

/**
 * 商家收费管理服务
 *
 * 年费账单自动生成、在线支付/手动确认到账、发票申请/开具。
 * 年费金额通过 SaasConfig 配置: billing.annual.fee (默认 ¥5000)
 */
@Service
public class MerchantBillingService {

    private static final Logger log = LoggerFactory.getLogger(MerchantBillingService.class);

    private final MerchantBillRepository billRepo;
    private final MerchantInvoiceRepository invoiceRepo;
    private final FactoryRepository factoryRepo;

    // 发票号码序号（生产环境可改用数据库序列）
    private static final AtomicLong invoiceSeq = new AtomicLong(1001);

    // 默认年费金额（从 SaasConfig 读取前使用）
    private static final BigDecimal DEFAULT_ANNUAL_FEE = BigDecimal.valueOf(5000);

    public MerchantBillingService(MerchantBillRepository billRepo,
                                  MerchantInvoiceRepository invoiceRepo,
                                  FactoryRepository factoryRepo) {
        this.billRepo = billRepo;
        this.invoiceRepo = invoiceRepo;
        this.factoryRepo = factoryRepo;
    }

    // ====== 账单管理 ======

    /**
     * 为指定商家生成年度账单
     */
    @Transactional
    public MerchantBill generateAnnualBill(Long merchantId, int year, BigDecimal amount) {
        // 检查是否已存在
        Optional<MerchantBill> existing = billRepo.findByMerchantIdAndBillYearAndBillType(
                merchantId, year, "ANNUAL_FEE");
        if (existing.isPresent()) {
            log.info("[Billing] 商家 {} {} 年账单已存在 id={}", merchantId, year, existing.get().getId());
            return existing.get();
        }

        MerchantBill bill = new MerchantBill();
        bill.setMerchantId(merchantId);
        bill.setBillYear(year);
        bill.setBillType("ANNUAL_FEE");
        bill.setAmount(amount != null ? amount : DEFAULT_ANNUAL_FEE);
        bill.setPaidAmount(BigDecimal.ZERO);
        bill.setStatus("UNPAID");
        bill.setDueDate(LocalDate.of(year, 12, 31));
        bill.setRemark(year + "年度系统服务费");
        bill = billRepo.save(bill);

        log.info("[Billing] 生成年费账单 id={} merchantId={} year={} amount={}",
                bill.getId(), merchantId, year, bill.getAmount());
        return bill;
    }

    /**
     * 批量生成所有 ACTIVE 商家的年度账单
     */
    @Transactional
    public int generateAllAnnualBills(int year, BigDecimal amount) {
        List<Factory> merchants = factoryRepo.findByStatus("ACTIVE");
        int count = 0;
        for (Factory m : merchants) {
            try {
                generateAnnualBill(m.getId(), year, amount);
                count++;
            } catch (Exception e) {
                log.error("[Billing] 生成商家 {} 年费账单失败: {}", m.getId(), e.getMessage());
            }
        }
        log.info("[Billing] 批量生成 {} 个商家年费账单 (year={})", count, year);
        return count;
    }

    /**
     * 标记账单为已支付（线下转账/手动确认）
     */
    @Transactional
    public MerchantBill markPaid(Long billId, String paymentMethod, String voucher, String remark) {
        MerchantBill bill = billRepo.findById(billId).orElse(null);
        if (bill == null) return null;

        if ("PAID".equals(bill.getStatus())) {
            log.warn("[Billing] 账单 {} 已支付，不可重复确认", billId);
            return bill;
        }

        bill.setStatus("PAID");
        bill.setPaidAmount(bill.getAmount());
        bill.setPaidAt(LocalDateTime.now());
        bill.setPaymentMethod(paymentMethod != null ? paymentMethod : "MANUAL");
        if (voucher != null) bill.setPaymentVoucher(voucher);
        if (remark != null) bill.setRemark(remark);
        billRepo.save(bill);

        log.info("[Billing] 账单 {} 确认到账 amount={} method={}", billId, bill.getAmount(), paymentMethod);
        return bill;
    }

    /**
     * 检查逾期账单
     */
    @Transactional
    public int checkOverdue() {
        List<MerchantBill> overdue = billRepo.findByStatusAndDueDateBefore("UNPAID", LocalDate.now());
        for (MerchantBill bill : overdue) {
            bill.setStatus("OVERDUE");
            billRepo.save(bill);
        }
        if (!overdue.isEmpty()) {
            log.warn("[Billing] 标记 {} 个账单为逾期", overdue.size());
        }
        return overdue.size();
    }

    // ====== 发票管理 ======

    /**
     * 申请发票
     */
    @Transactional
    public MerchantInvoice applyInvoice(Long billId, String invoiceType, String title,
                                        String taxId, String email, String remark) {
        MerchantBill bill = billRepo.findById(billId).orElse(null);
        if (bill == null || !"PAID".equals(bill.getStatus())) {
            log.warn("[Billing] 账单 {} 未支付，无法申请发票", billId);
            return null;
        }

        // 检查是否已有发票
        List<MerchantInvoice> existing = invoiceRepo.findByBillIdOrderByCreatedAtDesc(billId);
        boolean hasIssued = existing.stream().anyMatch(inv -> "ISSUED".equals(inv.getStatus()));
        if (hasIssued) {
            log.warn("[Billing] 账单 {} 已开具发票", billId);
            return null;
        }

        MerchantInvoice inv = new MerchantInvoice();
        inv.setBillId(billId);
        inv.setMerchantId(bill.getMerchantId());
        inv.setInvoiceType(invoiceType != null ? invoiceType : "NORMAL");
        inv.setTitle(title != null ? title : "发票");
        inv.setTaxId(taxId);
        inv.setAmount(bill.getPaidAmount());
        inv.setTaxRate(BigDecimal.valueOf(0.06));
        inv.setTaxAmount(bill.getPaidAmount().multiply(BigDecimal.valueOf(0.06))
                .divide(BigDecimal.ONE.add(BigDecimal.valueOf(0.06)), 2, RoundingMode.HALF_UP));
        inv.setStatus("PENDING");
        inv.setEmail(email);
        inv.setRemark(remark);
        inv = invoiceRepo.save(inv);

        log.info("[Billing] 申请发票 id={} billId={} amount={} type={}",
                inv.getId(), billId, inv.getAmount(), invoiceType);
        return inv;
    }

    /**
     * 开具发票（管理员确认）
     */
    @Transactional
    public MerchantInvoice issueInvoice(Long invoiceId, String invoiceNo, String fileUrl) {
        MerchantInvoice inv = invoiceRepo.findById(invoiceId).orElse(null);
        if (inv == null) return null;

        inv.setStatus("ISSUED");
        inv.setInvoiceNo(invoiceNo != null ? invoiceNo : generateInvoiceNo());
        inv.setFileUrl(fileUrl);
        inv.setIssuedAt(LocalDateTime.now());
        invoiceRepo.save(inv);

        log.info("[Billing] 开具发票 id={} no={}", invoiceId, inv.getInvoiceNo());
        return inv;
    }

    /**
     * 作废发票
     */
    @Transactional
    public MerchantInvoice cancelInvoice(Long invoiceId) {
        MerchantInvoice inv = invoiceRepo.findById(invoiceId).orElse(null);
        if (inv == null || !"ISSUED".equals(inv.getStatus())) return inv;

        inv.setStatus("CANCELLED");
        invoiceRepo.save(inv);
        log.info("[Billing] 作废发票 id={} no={}", invoiceId, inv.getInvoiceNo());
        return inv;
    }

    // ====== 查询 ======

    public List<MerchantBill> getBills(Long merchantId, String status) {
        if (status != null && !status.isBlank()) {
            return billRepo.findByMerchantIdAndStatusOrderByBillYearDesc(merchantId, status);
        }
        return billRepo.findByMerchantIdOrderByBillYearDesc(merchantId);
    }

    public List<MerchantBill> getAllBills(String status) {
        if (status != null && !status.isBlank()) {
            return billRepo.findByStatusAndDueDateBefore(status, LocalDate.now().plusYears(10));
        }
        return billRepo.findAll();
    }

    public List<MerchantInvoice> getInvoices(Long merchantId) {
        return invoiceRepo.findByMerchantIdOrderByCreatedAtDesc(merchantId);
    }

    public List<MerchantInvoice> getBillInvoices(Long billId) {
        return invoiceRepo.findByBillIdOrderByCreatedAtDesc(billId);
    }

    public double getTotalUnpaid(Long merchantId) {
        return billRepo.totalUnpaidByMerchant(merchantId);
    }

    public long getUnpaidCount() {
        return billRepo.countByStatus("UNPAID");
    }

    public long getOverdueCount() {
        return billRepo.countByStatus("OVERDUE");
    }

    // ====== 内部方法 ======

    private String generateInvoiceNo() {
        long seq = invoiceSeq.getAndIncrement();
        return "INV" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + String.format("%06d", seq % 1000000);
    }
}
