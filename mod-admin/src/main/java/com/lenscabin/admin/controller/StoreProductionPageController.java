package com.lenscabin.admin.controller;

import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * 生产管理占位 Controller
 *
 * 2026-09-08 备份提交 ed55445 在 FACTORY_ADMIN 菜单放了 /admin/store/production 链接，
 * 但从未有过控制器与模板，点击必 404。2026-10-24 按商户侧 BUG-004 占位页同一模式
 * 补占位页（此模块待开发），使路由回到 200；菜单入口已在上轮删除。
 * 将来真正实现生产管理功能时，把本类替换为真实业务控制器即可。
 */
@Controller
@RequestMapping("/admin/store/production")
public class StoreProductionPageController {

    @GetMapping({"", "/"})
    public String index(Model model) {
        model.addAttribute("pageTitle", "生产管理");
        // 注意：admin 模块 Thymeleaf prefix 是 classpath:/templates/，视图名必须带 admin/ 前缀
        // （商户模块 prefix 是 classpath:/templates/merchant/，视图名反而不带——两模块相反）
        return "admin/store/production";
    }
}
