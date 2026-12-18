package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SysLog;
import com.lenscabin.common.repository.SysLogRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 门店后台 — 系统日志（2026-08-06 reasonix 新增）
 */
@Controller
@RequestMapping("/admin/store/logs")
public class StoreLogsController {

    private static final Map<String, String> MODULE_LABELS = new LinkedHashMap<>();
    private static final Map<String, String> ACTION_LABELS = new LinkedHashMap<>();

    static {
        MODULE_LABELS.put("ADMIN", "系统设置");
        MODULE_LABELS.put("STORE", "门店");
        MODULE_LABELS.put("ORDER", "订单");
        MODULE_LABELS.put("INVENTORY", "库存");
        MODULE_LABELS.put("FRAME", "商品");
        MODULE_LABELS.put("PRODUCT", "商品");
        MODULE_LABELS.put("FINANCE", "财务");
        MODULE_LABELS.put("REFUND", "退款");
        MODULE_LABELS.put("MEMBER", "会员");
        MODULE_LABELS.put("STAFF", "店员");
        MODULE_LABELS.put("MARKETING", "营销");
        MODULE_LABELS.put("CONTENT", "内容");
        MODULE_LABELS.put("LOGIN", "登录");

        ACTION_LABELS.put("LOGIN", "登录");
        ACTION_LABELS.put("LOGOUT", "退出");
        ACTION_LABELS.put("CREATE", "新增");
        ACTION_LABELS.put("UPDATE", "修改");
        ACTION_LABELS.put("DELETE", "删除");
        ACTION_LABELS.put("EXPORT", "导出");
        ACTION_LABELS.put("APPROVE", "审核通过");
        ACTION_LABELS.put("REJECT", "驳回");
        ACTION_LABELS.put("REFUND", "退款");
    }

    private final SysLogRepository logRepo;

    public StoreLogsController(SysLogRepository logRepo) {
        this.logRepo = logRepo;
    }

    @GetMapping({"", "/"})
    public String logs(@RequestParam(required = false) String module,
                       @RequestParam(required = false) String result,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        String username = SessionUtils.currentUsername();
        List<SysLog> all = logRepo.findByUsernameOrderByCreatedAtDesc(username);
        String kw = keyword == null ? "" : keyword.trim().toLowerCase(Locale.ROOT);
        List<SysLog> filtered = all.stream()
                .filter(l -> module == null || module.isEmpty() || module.equals(l.getModule()))
                .filter(l -> result == null || result.isEmpty() || result.equals(l.getResult()))
                .filter(l -> kw.isEmpty()
                        || contains(l.getDetail(), kw)
                        || contains(l.getOperation(), kw)
                        || contains(l.getModule(), kw))
                .toList();
        model.addAttribute("logs", filtered);
        long countAll = all.size();
        long countOk = all.stream().filter(l -> "SUCCESS".equals(l.getResult())).count();
        long countFail = all.stream().filter(l -> !"SUCCESS".equals(l.getResult())).count();
        model.addAttribute("countAll", countAll);
        model.addAttribute("countOk", countOk);
        model.addAttribute("countFail", countFail);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("日志总数", countAll),
                ListStats.stat("成功", countOk, "ok"),
                ListStats.stat("失败", countFail, "danger")
        ));
        model.addAttribute("modules", all.stream().map(SysLog::getModule).filter(m -> m != null && !m.isEmpty())
                .distinct().sorted().toList());
        model.addAttribute("moduleLabels", MODULE_LABELS);
        model.addAttribute("actionLabels", ACTION_LABELS);
        model.addAttribute("module", module);
        model.addAttribute("result", result);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "系统日志");
        return "admin/store/logs";
    }

    private static boolean contains(String src, String kw) {
        return src != null && src.toLowerCase(Locale.ROOT).contains(kw);
    }
}
