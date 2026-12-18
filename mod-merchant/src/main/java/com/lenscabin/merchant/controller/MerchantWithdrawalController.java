package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Withdrawal;
import com.lenscabin.common.repository.WithdrawalRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

/** 门店后台 — 提现管理 */
@Controller
@RequestMapping("/merchant/withdrawals")
public class MerchantWithdrawalController {

    private final WithdrawalRepository withdrawalRepo;

    public MerchantWithdrawalController(WithdrawalRepository withdrawalRepo) {
        this.withdrawalRepo = withdrawalRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Withdrawal> list = storeId != null ? withdrawalRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        model.addAttribute("withdrawals", list);
        // 指标卡统计口径：本店全量提现申请
        long pending = list.stream().filter(w -> "PENDING".equals(w.getStatus())).count();
        long approved = list.stream().filter(w -> "APPROVED".equals(w.getStatus())).count();
        long paid = list.stream().filter(w -> "PAID".equals(w.getStatus())).count();
        long rejected = list.stream().filter(w -> "REJECTED".equals(w.getStatus())).count();
        BigDecimal totalAmount = list.stream()
                .map(w -> w.getAmount() != null ? w.getAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("提现申请总数", list.size()),
                ListStats.stat("待审核", pending, "warn"),
                ListStats.stat("已通过", approved, "ok"),
                ListStats.stat("已打款", paid, "ok"),
                ListStats.stat("已拒绝", rejected, "danger"),
                ListStats.stat("累计申请金额", "¥" + totalAmount, "accent")
        ));
        model.addAttribute("pageTitle", "提现管理");
        return "withdrawals";
    }

    @PostMapping("/apply")
    public String apply(@RequestParam BigDecimal amount,
                        @RequestParam(required = false) String bankAccount,
                        RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Withdrawal w = new Withdrawal();
        w.setStoreId(storeId);
        w.setApplicantId(MerchantSessionUtils.currentUserId());
        w.setAmount(amount);
        w.setBankAccount(bankAccount);
        w.setStatus("PENDING");
        withdrawalRepo.save(w);
        ra.addFlashAttribute("success", "提现申请已提交：¥" + amount);
        return "redirect:/merchant/withdrawals";
    }

    @PostMapping("/audit/{id}")
    public String audit(@PathVariable Long id,
                        @RequestParam String action,
                        @RequestParam(required = false) String rejectReason,
                        RedirectAttributes ra) {
        withdrawalRepo.findById(id).ifPresent(w -> {
            if ("approve".equals(action)) {
                w.setStatus("APPROVED");
            } else {
                w.setStatus("REJECTED");
                w.setRejectReason(rejectReason);
            }
            withdrawalRepo.save(w);
        });
        ra.addFlashAttribute("success", "提现申请已处理");
        return "redirect:/merchant/withdrawals";
    }
}
