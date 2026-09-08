package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreRefund;
import com.lenscabin.common.repository.StoreRefundRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.stream.Collectors;

/** ???? - ??/???? */
@Controller
@RequestMapping("/merchant/refunds")
public class MerchantRefundController {

    private final StoreRefundRepository refundRepo;

    public MerchantRefundController(StoreRefundRepository refundRepo) {
        this.refundRepo = refundRepo;
    }

    @GetMapping({"", "/"})
    public String refunds(@RequestParam(required = false) String orderSource,
                          @RequestParam(required = false) String afterSaleType,
                          @RequestParam(required = false) String status,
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

        model.addAttribute("refunds", list);
        model.addAttribute("orderSource", orderSource);
        model.addAttribute("afterSaleType", afterSaleType);
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "????");
        return "refunds";
    }

    @PostMapping("/audit/{id}")
    public String audit(@PathVariable Long id,
                        @RequestParam String action,
                        @RequestParam(required = false) String rejectReason,
                        RedirectAttributes ra) {
        refundRepo.findById(id).ifPresent(r -> {
            if ("approve".equals(action)) {
                r.setStatus("APPROVED");
            } else if ("complete".equals(action)) {
                r.setStatus("COMPLETED");
            } else {
                r.setStatus("REJECTED");
                r.setRejectReason(rejectReason);
            }
            r.setHandledBy(MerchantSessionUtils.currentUsername());
            refundRepo.save(r);
        });
        ra.addFlashAttribute("success", "???????");
        return "redirect:/merchant/refunds";
    }
}
