package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Withdrawal;
import com.lenscabin.common.repository.WithdrawalRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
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
        model.addAttribute("withdrawals", storeId != null ? withdrawalRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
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
