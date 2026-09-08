package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.repository.SysLogRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

/**
 * 门店后台 — 系统日志（2026-08-06 reasonix 新增）
 */
@Controller
@RequestMapping("/admin/store/logs")
public class StoreLogsController {

    private final SysLogRepository logRepo;

    public StoreLogsController(SysLogRepository logRepo) {
        this.logRepo = logRepo;
    }

    @GetMapping({"", "/"})
    public String logs(@RequestParam(required = false) String module, Model model) {
        String username = SessionUtils.currentUsername();
        model.addAttribute("logs", logRepo.findByUsernameOrderByCreatedAtDesc(username));
        model.addAttribute("pageTitle", "系统日志");
        return "admin/store/logs";
    }
}
