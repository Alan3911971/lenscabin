package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Commission;
import com.lenscabin.common.repository.CommissionRepository;
import com.lenscabin.common.repository.SettlementRepository;
import com.lenscabin.common.repository.WithdrawalRepository;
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
        Long storeId = SessionUtils.currentStoreId();
        model.addAllAttributes(financeService.getFinanceOverview(storeId));
        model.addAttribute("pageTitle", "财务概览");
        return "admin/store/finance/overview";
    }

    @GetMapping("/statement")
    public String statement(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        model.addAttribute("settlements", settlementRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        model.addAttribute("pageTitle", "对账单");
        return "admin/store/finance/settlements";
    }

    @GetMapping("/withdraw")
    public String withdraw(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        model.addAttribute("withdrawals", withdrawalRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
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
        Long storeId = SessionUtils.currentStoreId();
        List<Commission> commissions = commissionRepo.findAll().stream()
                .filter(c -> storeId != null && storeId.equals(c.getStoreId()))
                .sorted(Comparator.comparing(Commission::getCreatedAt,
                        Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());
        model.addAttribute("commissions", commissions);
        model.addAttribute("pageTitle", "导购佣金结算");
        return "admin/store/finance/commissions";
    }

    @PostMapping("/calculate")
    public String calculate(@RequestParam(required = false) String period, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        if (period == null || period.isBlank()) {
            period = LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM"));
        }
        financeService.calculateCommission(storeId, period);
        ra.addFlashAttribute("success", "佣金已按周期 " + period + " 计算完成");
        return "redirect:/admin/store/finance/guide-commission";
    }

    @GetMapping("/dividend")
    public String dividend(Model model) {
        model.addAttribute("pageTitle", "分红结算");
        return "admin/store/finance/dividend";
    }
}
