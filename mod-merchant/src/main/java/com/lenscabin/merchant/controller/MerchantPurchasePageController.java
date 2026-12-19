package com.lenscabin.merchant.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 商家后台 — 门店采购页面路由 (PROC-7/8)
 * 注意: 商家应用 thymeleaf prefix = classpath:/templates/merchant/, 故模板名不加 merchant/ 前缀。
 * 路径带 -new 后缀,避免与 codex PROC-4 编译后的 MerchantPurchaseController(/merchant/store-purchases) 冲突。
 * API 契约:
 *   GET  /merchant/store-purchases
 *   GET  /merchant/store-purchases/{id}
 *   POST /merchant/store-purchases/{id}/convert-to-work-order
 *   POST /merchant/store-purchases/{id}/ship
 *   POST /merchant/store-purchases/{id}/payment?settlementType=&paymentStatus=&paymentAmount=
 */
@Controller
@RequestMapping("/merchant")
public class MerchantPurchasePageController {

    /** PROC-7: 商家ERP采购看板页 (验收路径 /merchant/purchase) */
    @GetMapping({"/store-purchases-new", "/purchase"})
    public String kanban(Model model) {
        model.addAttribute("pageTitle", "门店采购看板");
        return "store-purchases-new";
    }

    /** PROC-8: 商家出库页 */
    @GetMapping("/store-purchase-outbound-new")
    public String outbound(Model model) {
        model.addAttribute("pageTitle", "采购出库");
        return "store-purchase-outbound-new";
    }

    /** PROC-8: 商家付款页 */
    @GetMapping("/store-purchase-payments-new")
    public String payments(Model model) {
        model.addAttribute("pageTitle", "门店采购付款管理");
        return "store-purchase-payments-new";
    }
}
