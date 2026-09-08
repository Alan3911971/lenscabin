package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * PH1-13 门店库存管理前端页面 (契约先行)。
 * 数据接口走 StoreInventoryApiController (/admin/store/inventory/api/*),
 * 本 Controller 只负责渲染页面模板。
 */
@Controller
@RequestMapping("/admin/store/stock")
public class StoreStockPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/inventory";
    }
}
