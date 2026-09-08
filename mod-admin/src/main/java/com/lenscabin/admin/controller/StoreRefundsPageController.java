package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.repository.StoreRefundRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

/**
 * 门店后台 — 退款管理（2026-08-06 reasonix 接线，复用退换货状态机数据）
 */
@Controller
@RequestMapping("/admin/store/refunds")
public class StoreRefundsPageController {

    private final StoreRefundRepository refundRepo;

    public StoreRefundsPageController(StoreRefundRepository refundRepo) {
        this.refundRepo = refundRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String status, Model model) {
        Long storeId = SessionUtils.currentStoreId();
        model.addAttribute("refunds",
                status != null && !status.isBlank()
                        ? refundRepo.findByStoreIdAndStatusOrderByCreatedAtDesc(storeId, status)
                        : refundRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        model.addAttribute("pageTitle", "退款管理");
        return "admin/store/refund-list";
    }
}
