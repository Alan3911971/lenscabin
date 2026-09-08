package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * PH1-23 交接班管理前端页面 (契约先行)。
 * 数据接口走 PH1-10 契约 StoreShiftHandoverController (/admin/store/service/handover/*),
 * 本 Controller 只负责渲染页面模板, 路径带 -new 后缀避免与后端契约路径冲突。
 */
@Controller
@RequestMapping("/admin/store/handover-new")
public class StoreHandoverPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/handover";
    }
}
