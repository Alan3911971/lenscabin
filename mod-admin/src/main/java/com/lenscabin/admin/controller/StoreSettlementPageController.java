package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * PH1-23 日结对账前端页面 (契约先行)。
 * 数据接口走 PH1-10 契约 StoreDailySettlementController (/admin/store/service/settlement/*),
 * 本 Controller 只负责渲染页面模板, 路径带 -new 后缀避免与后端契约路径冲突。
 */
@Controller
@RequestMapping("/admin/store/settlement-new")
public class StoreSettlementPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/settlement";
    }
}
