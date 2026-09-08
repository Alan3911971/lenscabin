package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * PH1-24 取镜管理前端页面 (契约先行)。
 * 数据接口走 StorePickupController 增量 /admin/store/pickup/api/* (PH1-16 取镜增强),
 * 本 Controller 只负责渲染页面模板。
 */
@Controller
@RequestMapping("/admin/store/pickup-new")
public class StorePickupPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/pickup";
    }
}
