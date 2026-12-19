package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.SessionUser;
import com.lenscabin.saas.service.StoreReportService;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Map;

/**
 * 门店数据报表 REST API (PH1-21)
 * 路径: /admin/store/report/api (与旧 Thymeleaf 页 StoreReportController /admin/store/report 不冲突)
 * 供前端 report.html 5 Tab Chart.js 调用。
 * 权限: 模块 key "report" 仅 MANAGER 默认开(业绩数据敏感)。
 */
@RestController
@RequestMapping("/admin/store/report/api")
public class StoreReportApiController {

    private final StoreReportService reportService;

    public StoreReportApiController(StoreReportService reportService) {
        this.reportService = reportService;
    }

    private Long storeId() {
        Long sid = SessionUtils.currentStoreId();
        return sid != null ? sid : 1L;
    }

    private boolean noReportPerm() {
        SessionUser u = SessionUtils.currentUser();
        return u == null || !u.hasPermission("report");
    }

    /** endDate +1 天含当天 (ARCH-1 约定) */
    private LocalDateTime[] range(String start, String end) {
        LocalDate s = start != null && !start.isBlank() ? LocalDate.parse(start) : LocalDate.now().minusMonths(1);
        LocalDate e = end != null && !end.isBlank() ? LocalDate.parse(end) : LocalDate.now();
        return new LocalDateTime[]{s.atStartOfDay(), e.plusDays(1).atStartOfDay()};
    }

    /** 营业额 (日/周/月) */
    @GetMapping("/revenue")
    public Map<String, Object> revenue(@RequestParam(required = false) String start,
                                       @RequestParam(required = false) String end,
                                       @RequestParam(defaultValue = "day") String granularity) {
        if (noReportPerm()) return Map.of("success", false, "message", "无报表模块权限");
        LocalDateTime[] r = range(start, end);
        return Map.of("success", true, "data", reportService.revenue(storeId(), r[0], r[1], granularity));
    }

    /** 配镜量 */
    @GetMapping("/volume")
    public Map<String, Object> volume(@RequestParam(required = false) String start,
                                      @RequestParam(required = false) String end) {
        if (noReportPerm()) return Map.of("success", false, "message", "无报表模块权限");
        LocalDateTime[] r = range(start, end);
        return Map.of("success", true, "data", reportService.volume(storeId(), r[0], r[1]));
    }

    /** 镜架/镜片销售排行 */
    @GetMapping("/ranking")
    public Map<String, Object> ranking(@RequestParam(required = false) String start,
                                       @RequestParam(required = false) String end,
                                       @RequestParam(defaultValue = "frame") String type) {
        if (noReportPerm()) return Map.of("success", false, "message", "无报表模块权限");
        LocalDateTime[] r = range(start, end);
        return Map.of("success", true, "data", reportService.ranking(storeId(), r[0], r[1], type));
    }

    /** 客流量 */
    @GetMapping("/traffic")
    public Map<String, Object> traffic(@RequestParam(required = false) String start,
                                       @RequestParam(required = false) String end) {
        if (noReportPerm()) return Map.of("success", false, "message", "无报表模块权限");
        LocalDateTime[] r = range(start, end);
        return Map.of("success", true, "data", reportService.traffic(storeId(), r[0], r[1]));
    }

    /** 店员业绩 */
    @GetMapping("/staff")
    public Map<String, Object> staff(@RequestParam(required = false) String start,
                                     @RequestParam(required = false) String end) {
        if (noReportPerm()) return Map.of("success", false, "message", "无报表模块权限");
        LocalDateTime[] r = range(start, end);
        return Map.of("success", true, "data", reportService.staff(storeId(), r[0], r[1]));
    }
}
