package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 门店库存管理页面。
 * 数据接口走 StoreInventoryApiController (/admin/store/inventory/api/*), 本 Controller 只负责渲染页面模板。
 * 进销存只有一个页面：/admin/store/stock（侧栏入口）与 /admin/store/inventory 渲染同一模板；
 * 旧的表单版库存页（inventory-list.html、inventory-logs.html 及其入库/出库/报损表单接口）已删除。
 */
@Controller
@RequestMapping({"/admin/store/stock", "/admin/store/inventory"})
public class StoreStockPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/inventory";
    }
}
