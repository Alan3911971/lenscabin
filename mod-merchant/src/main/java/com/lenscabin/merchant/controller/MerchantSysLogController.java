package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SysLog;
import com.lenscabin.common.repository.SysLogRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;

/** 门店后台 — 系统日志 */
@Controller
@RequestMapping("/merchant/sys-logs")
public class MerchantSysLogController {

    private final SysLogRepository sysLogRepo;

    public MerchantSysLogController(SysLogRepository sysLogRepo) {
        this.sysLogRepo = sysLogRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        model.addAttribute("logs", sysLogRepo.findTop100ByOrderByCreatedAtDesc());
        model.addAttribute("pageTitle", "系统日志");
        return "sys-logs";
    }
}
