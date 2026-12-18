package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Commission;
import com.lenscabin.common.repository.CommissionRepository;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.common.repository.WithdrawalRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.FinanceService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Comparator;
import java.util.List;
import java.util.stream.Collectors;

/**
 * 门店后台 — 财务管理（财务概览 / 对账单 / 提现管理 / 导购佣金 / 分红）
 */
@Controller
@RequestMapping("/admin/store/finance")
public class StoreFinanceController {

    private final FinanceService financeService;
    private final SettlementRepository settlementRepo;
    private final WithdrawalRepository withdrawalRepo;
    private final CommissionRepository commissionRepo;

    public StoreFinanceController(FinanceService financeService,
                                  SettlementRepository settlementRepo,
                                  WithdrawalRepository withdrawalRepo,
                                  CommissionRepository commissionRepo) {
        this.financeService = financeService;
        this.settlementRepo = settlementRepo;
        this.withdrawalRepo = withdrawalRepo;
        this.commissionRepo = commissionRepo;
    }

    @GetMapping("/overview")
    public String overview(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        model.addAllAttributes(financeService.getFinanceOverview(storeId));
        model.addAttribute("pageTitle", "财务概览");
        return "admin/store/finance/overview";
    }

    @GetMapping("/statement")
    public String statement(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<com.lenscabin.common.entity.Settlement> settlements = settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("settlements", settlements);
        long pending = settlements.stream().filter(s -> "PENDING".equals(s.getStatus())).count();
        long settled = settlements.stream().filter(s -> "SETTLED".equals(s.getStatus())).count();
        long paid = settlements.stream().filter(s -> "PAID".equals(s.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("结算单", settlements.size(), "accent"),
                ListStats.stat("待结算", pending, "warn"),
                ListStats.stat("已结算", settled),
                ListStats.stat("已打款", paid, "ok")));
        model.addAttribute("pageTitle", "对账单");
        return "admin/store/finance/settlements";
    }

    @GetMapping("/withdraw")
    public String withdraw(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<com.lenscabin.common.entity.Withdrawal> withdrawals = withdrawalRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("withdrawals", withdrawals);
        long pending = withdrawals.stream().filter(w -> "PENDING".equals(w.getStatus()) || "APPROVED".equals(w.getStatus())).count();
        long paid = withdrawals.stream().filter(w -> "PAID".equals(w.getStatus())).count();
        long rejected = withdrawals.stream().filter(w -> "REJECTED".equals(w.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("提现申请", withdrawals.size(), "accent"),
                ListStats.stat("待处理", pending, "warn"),
                ListStats.stat("已打款", paid, "ok"),
                ListStats.stat("已驳回", rejected, "danger")));
        model.addAttribute("pageTitle", "提现管理");
        return "admin/store/finance/withdrawals";
    }

    @PostMapping("/withdraw/approve/{id}")
    public String approveWithdraw(@PathVariable Long id, RedirectAttributes ra) {
        financeService.approveWithdrawal(id);
        ra.addFlashAttribute("success", "提现申请已批准");
        return "redirect:/admin/store/finance/withdraw";
    }

    @GetMapping("/guide-commission")
    public String guideCommission(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<Commission> commissions = commissionRepo.findAll().stream()
                .filter(c -> storeId != null && storeId.equals(c.getStoreId()))
                .sorted(Comparator.comparing(Commission::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
        model.addAttribute("commissions", commissions);
        long pending = commissions.stream().filter(c -> "PENDING".equals(c.getStatus())).count();
        long settled = commissions.stream().filter(c -> "SETTLED".equals(c.getStatus())).count();
        long paid = commissions.stream().filter(c -> "PAID".equals(c.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("佣金记录", commissions.size(), "accent"),
                ListStats.stat("待结算", pending, "warn"),
                ListStats.stat("已结算", settled),
                ListStats.stat("已发放", paid, "ok")));
        model.addAttribute("pageTitle", "导购佣金结算");
        return "admin/store/finance/commissions";
    }

    @PostMapping("/calculate")
    public String calculate(@RequestParam(required = false) String period, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        if (period == null || period.isBlank()) {
            period = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM"));
        }
        financeService.calculateCommission(storeId, period);
        ra.addFlashAttribute("success", "佣金已按周期 " + period + " 计算完成");
        return "redirect:/admin/store/finance/guide-commission";
    }
}
