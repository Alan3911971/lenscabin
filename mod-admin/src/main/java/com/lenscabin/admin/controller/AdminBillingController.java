package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.entity.MerchantBill;
import com.lenscabin.common.entity.MerchantInvoice;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.MerchantInvoiceRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.MerchantBillingService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/**
 * 收费管理 Controller
 *
 * 年费账单查看/生成/确认到账、发票申请/开具、逾期管理
 */
@Controller
@RequestMapping("/admin/billing")
public class AdminBillingController {

    private final MerchantBillingService billingService;
    private final FactoryRepository factoryRepo;
    private final MerchantInvoiceRepository invoiceRepo;

    public AdminBillingController(MerchantBillingService billingService,
                                  FactoryRepository factoryRepo,
                                  MerchantInvoiceRepository invoiceRepo) {
        this.billingService = billingService;
        this.factoryRepo = factoryRepo;
        this.invoiceRepo = invoiceRepo;
    }

    /**
     * 收费管理首页
     */
    @GetMapping
    public String index(@RequestParam(required = false) String status,
                        @RequestParam(required = false) Long merchantId,
                        Model model) {
        List<MerchantBill> bills;
        if (merchantId != null) {
            bills = billingService.getBills(merchantId, status);
        } else {
            bills = billingService.getAllBills(status);
        }
        List<Factory> merchants = factoryRepo.findByStatus("ACTIVE");

        model.addAttribute("bills", bills);
        model.addAttribute("merchants", merchants);
        model.addAttribute("status", status);
        model.addAttribute("merchantId", merchantId);
        model.addAttribute("unpaidCount", billingService.getUnpaidCount());
        model.addAttribute("overdueCount", billingService.getOverdueCount());
        // 指标卡：口径为全量账单（不受 status / merchantId 筛选影响）
        List<MerchantBill> allBills = billingService.getAllBills(null);
        long paidBillCount = allBills.stream().filter(b -> "PAID".equals(b.getStatus())).count();
        BigDecimal paidTotal = allBills.stream()
                .map(b -> b.getPaidAmount() != null ? b.getPaidAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("账单总数", allBills.size()),
                ListStats.stat("已支付", paidBillCount, "ok"),
                ListStats.stat("待支付", billingService.getUnpaidCount(), "warn"),
                ListStats.stat("已逾期", billingService.getOverdueCount(), "danger"),
                ListStats.stat("已收款金额", "¥" + paidTotal.setScale(2, RoundingMode.HALF_UP).toPlainString(), "accent")
        ));
        model.addAttribute("pageTitle", "知遇会员收款");
        return "admin/billing/index";
    }

    /**
     * 生成年费账单
     */
    @PostMapping("/generate")
    public String generateBill(@RequestParam Long merchantId,
                               @RequestParam int year,
                               @RequestParam(defaultValue = "5000") BigDecimal amount,
                               RedirectAttributes ra) {
        billingService.generateAnnualBill(merchantId, year, amount);
        ra.addFlashAttribute("success", "年费账单已生成");
        return "redirect:/admin/billing?merchantId=" + merchantId;
    }

    /**
     * 批量生成所有商家年费账单
     */
    @PostMapping("/generate-all")
    public String generateAll(@RequestParam int year,
                              @RequestParam(defaultValue = "5000") BigDecimal amount,
                              RedirectAttributes ra) {
        int count = billingService.generateAllAnnualBills(year, amount);
        ra.addFlashAttribute("success", "已为 " + count + " 个商家生成 " + year + " 年年费账单");
        return "redirect:/admin/billing";
    }

    /**
     * 确认到账（手动标记已支付）
     */
    @PostMapping("/pay/{billId}")
    public String markPaid(@PathVariable Long billId,
                           @RequestParam(defaultValue = "MANUAL") String paymentMethod,
                           @RequestParam(required = false) String voucher,
                           @RequestParam(required = false) String remark,
                           RedirectAttributes ra) {
        MerchantBill bill = billingService.markPaid(billId, paymentMethod, voucher, remark);
        if (bill != null) {
            ra.addFlashAttribute("success", "账单已确认到账");
        } else {
            ra.addFlashAttribute("error", "账单不存在或已支付");
        }
        return "redirect:/admin/billing?merchantId=" + (bill != null ? bill.getMerchantId() : "");
    }

    /**
     * 检查逾期
     */
    @PostMapping("/check-overdue")
    public String checkOverdue(RedirectAttributes ra) {
        int count = billingService.checkOverdue();
        ra.addFlashAttribute("success", "已检查逾期，标记 " + count + " 个账单");
        return "redirect:/admin/billing";
    }

    // ====== 发票管理 ======

    /**
     * 发票列表
     */
    @GetMapping("/invoices")
    public String invoices(@RequestParam(required = false) Long merchantId,
                           Model model) {
        List<MerchantInvoice> invoices;
        if (merchantId != null) {
            invoices = billingService.getInvoices(merchantId);
        } else {
            invoices = billingService.getInvoices(null);
        }
        model.addAttribute("invoices", invoices);
        model.addAttribute("merchants", factoryRepo.findByStatus("ACTIVE"));
        model.addAttribute("merchantId", merchantId);
        // 指标卡：口径为全量发票（不受 merchantId 筛选影响）
        List<MerchantInvoice> allInvoices = invoiceRepo.findAll();
        long pendingInv = allInvoices.stream().filter(i -> "PENDING".equals(i.getStatus())).count();
        long issuedInv = allInvoices.stream().filter(i -> "ISSUED".equals(i.getStatus())).count();
        long cancelledInv = allInvoices.stream().filter(i -> "CANCELLED".equals(i.getStatus())).count();
        BigDecimal issuedAmount = allInvoices.stream()
                .filter(i -> "ISSUED".equals(i.getStatus()))
                .map(i -> i.getAmount() != null ? i.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("发票总数", allInvoices.size()),
                ListStats.stat("待开具", pendingInv, "warn"),
                ListStats.stat("已开具", issuedInv, "ok"),
                ListStats.stat("已作废", cancelledInv, "danger"),
                ListStats.stat("开票金额", "¥" + issuedAmount.setScale(2, RoundingMode.HALF_UP).toPlainString(), "accent")
        ));
        model.addAttribute("pageTitle", "发票管理");
        return "admin/billing/invoices";
    }

    /**
     * 申请发票（管理员代申请）
     */
    @PostMapping("/invoices/apply")
    public String applyInvoice(@RequestParam Long billId,
                               @RequestParam(defaultValue = "NORMAL") String invoiceType,
                               @RequestParam String title,
                               @RequestParam(required = false) String taxId,
                               @RequestParam(required = false) String email,
                               @RequestParam(required = false) String remark,
                               RedirectAttributes ra) {
        MerchantInvoice inv = billingService.applyInvoice(billId, invoiceType, title, taxId, email, remark);
        if (inv != null) {
            ra.addFlashAttribute("success", "发票申请已提交");
        } else {
            ra.addFlashAttribute("error", "账单未支付或已开具发票");
        }
        return "redirect:/admin/billing/invoices";
    }

    /**
     * 开具发票
     */
    @PostMapping("/invoices/issue/{id}")
    public String issueInvoice(@PathVariable Long id,
                               @RequestParam(required = false) String invoiceNo,
                               @RequestParam(required = false) String fileUrl,
                               RedirectAttributes ra) {
        billingService.issueInvoice(id, invoiceNo, fileUrl);
        ra.addFlashAttribute("success", "发票已开具");
        return "redirect:/admin/billing/invoices";
    }

    /**
     * 作废发票
     */
    @PostMapping("/invoices/cancel/{id}")
    public String cancelInvoice(@PathVariable Long id,
                                RedirectAttributes ra) {
        billingService.cancelInvoice(id);
        ra.addFlashAttribute("success", "发票已作废");
        return "redirect:/admin/billing/invoices";
    }
}
