package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SysLog;
import com.lenscabin.common.repository.SysLogRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.Objects;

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
        List<SysLog> logs = sysLogRepo.findTop100ByOrderByCreatedAtDesc();
        model.addAttribute("logs", logs);
        // 指标卡（2026-12-17 列表页标准块）：口径为本次查询到的全量最近日志（最多 100 条）
        long ok = logs.stream().filter(l -> "SUCCESS".equals(l.getResult())).count();
        long fail = logs.size() - ok;
        long modules = logs.stream().map(SysLog::getModule).filter(Objects::nonNull)
                .map(String::trim).filter(s -> !s.isEmpty()).distinct().count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("日志条数", logs.size()),
                ListStats.stat("成功", ok, "ok"),
                ListStats.stat("失败", fail, fail > 0 ? "danger" : ""),
                ListStats.stat("涉及模块", modules)
        ));
        model.addAttribute("pageTitle", "系统日志");
        return "sys-logs";
    }
}
