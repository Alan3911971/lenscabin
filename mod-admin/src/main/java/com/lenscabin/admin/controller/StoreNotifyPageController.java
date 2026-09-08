package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * PH1-21 通知中心前端页面。
 * 数据接口走 StoreNotifyApiController (/admin/store/notify/api/*),
 * 本 Controller 只负责渲染页面模板。
 */
@Controller
@RequestMapping("/admin/store/notify")
public class StoreNotifyPageController {

    @GetMapping({"", "/"})
    public String page() {
        return "admin/store/notify";
    }

    /** 模板管理页 (仅店长, 接口层已鉴权) */
    @GetMapping("/templates")
    public String templatesPage() {
        return "admin/store/notify-templates";
    }
}
