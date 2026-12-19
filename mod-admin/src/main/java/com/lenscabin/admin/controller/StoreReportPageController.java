package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * PH1-21 数据报表前端页面 (路径 -new 后缀避免与旧 StoreReportController /admin/store/report 冲突)。
 * 数据接口走 StoreReportApiController (/admin/store/report/api/*),
 * 本 Controller 只负责渲染页面模板。
 */
@Controller
@RequestMapping("/admin/store/report-new")
public class StoreReportPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/report";
    }
}
