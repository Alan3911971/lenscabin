package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 取镜管理统一入口为 /admin/store/pickup（由 StorePickupController 渲染 admin/store/pickup）。
 * /admin/store/pickup-new 是重做期间的临时地址，这里只做跳转，避免已保存的地址失效。
 */
@Controller
@RequestMapping("/admin/store/pickup-new")
public class StorePickupPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "redirect:/admin/store/pickup";
    }
}
