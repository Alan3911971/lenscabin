package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.DayOfWeek;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.*;

/**
 * 门店数据报表 + 营业看板
 */
@Controller
@RequestMapping("/admin/store/report")
public class StoreReportController {

    private final SpectacleOrderRepository orderRepo;
    private final QuotaConsumptionRepository quotaRepo;
    private final StoreRepository storeRepo;
    private final StoreFrameInventoryRepository inventoryRepo;

    public StoreReportController(SpectacleOrderRepository orderRepo,
                                  QuotaConsumptionRepository quotaRepo,
                                  StoreRepository storeRepo,
                                  StoreFrameInventoryRepository inventoryRepo) {
        this.orderRepo = orderRepo;
        this.quotaRepo = quotaRepo;
        this.storeRepo = storeRepo;
        this.inventoryRepo = inventoryRepo;
    }

    /** 数据报表页 (PH1-21 5 Tab Chart.js, 数据走 /admin/store/report/api/*) */
    @GetMapping
    public String reportPage() {
        return "admin/store/report";
    }

    /** 旧营业看板 (保留, 移至 /dashboard) */
    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        Long storeId = SessionUtils.currentStoreId();
        if (storeId == null) storeId = 0L;

        LocalDate today = LocalDate.now();
        LocalDate weekStart = today.with(DayOfWeek.MONDAY);

        // 只查当前门店的订单
        var orders = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        long weekOrders = orders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().toLocalDate().isAfter(weekStart.minusDays(1)))
                .count();
        long todayOrders = orders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().toLocalDate().equals(today))
                .count();

        // 营收
        BigDecimal weekRevenue = orders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().toLocalDate().isAfter(weekStart.minusDays(1)))
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal todayRevenue = orders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().toLocalDate().equals(today))
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // 库存预警（只查当前门店）
        var inventories = inventoryRepo.findByStoreId(storeId);
        long lowStock = inventories.stream().filter(i -> i.getQuantity() < 5).count();

        // 额度消耗
        long tryonUsed = quotaRepo.countByStoreIdAndQuotaType(storeId, "TRYON");
        long modelUsed = quotaRepo.countByStoreIdAndQuotaType(storeId, "MODEL");

        // 订单状态分布
        Map<String, Long> orderStatus = new LinkedHashMap<>();
        for (SpectacleOrder o : orders) {
            String s = o.getStatus() != null ? o.getStatus() : "UNKNOWN";
            orderStatus.merge(s, 1L, Long::sum);
        }

        // 当月订单（用于月度趋势）
        var monthOrders = orders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().toLocalDate().getMonth() == today.getMonth())
                .toList();
        String monthTrend = monthOrders.size() > (weekOrders > 0 ? weekOrders : 1)
                ? "up" : "down";

        // ═══ 产品销量分析 ═══
        // 镜架销量排名（按frameName统计，取TOP10）
        Map<String, Long> frameSales = new LinkedHashMap<>();
        orders.stream()
                .filter(o -> o.getFrameName() != null && !o.getFrameName().isBlank())
                .forEach(o -> frameSales.merge(o.getFrameName(), 1L, Long::sum));
        var topFrames = frameSales.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(10).toList();

        // 镜片销量排名
        Map<String, Long> lensSales = new LinkedHashMap<>();
        orders.stream()
                .filter(o -> o.getLensName() != null && !o.getLensName().isBlank())
                .forEach(o -> lensSales.merge(o.getLensName(), 1L, Long::sum));
        var topLenses = lensSales.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .limit(10).toList();

        // 收入构成
        BigDecimal totalFrameRev = orders.stream()
                .map(o -> o.getFramePrice() != null ? o.getFramePrice() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalLensRev = orders.stream()
                .map(o -> o.getLensPrice() != null ? o.getLensPrice() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalProcessingRev = orders.stream()
                .map(o -> o.getProcessingFee() != null ? o.getProcessingFee() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal totalRevenue = totalFrameRev.add(totalLensRev).add(totalProcessingRev);
        String frameRevPct = totalRevenue.compareTo(BigDecimal.ZERO) > 0
                ? String.format("%.1f%%", totalFrameRev.multiply(BigDecimal.valueOf(100)).divide(totalRevenue, 1, java.math.RoundingMode.HALF_UP).doubleValue())
                : "0%";

        model.addAttribute("todayOrders", todayOrders);
        model.addAttribute("weekOrders", weekOrders);
        model.addAttribute("todayRevenue", todayRevenue);
        model.addAttribute("weekRevenue", weekRevenue);
        model.addAttribute("lowStock", lowStock);
        model.addAttribute("tryonUsed", tryonUsed);
        model.addAttribute("modelUsed", modelUsed);
        model.addAttribute("orderStatus", orderStatus);
        model.addAttribute("monthTrend", monthTrend);
        model.addAttribute("totalOrders", orders.size());
        model.addAttribute("topFrames", topFrames);
        model.addAttribute("topLenses", topLenses);
        model.addAttribute("totalFrameRev", totalFrameRev);
        model.addAttribute("totalLensRev", totalLensRev);
        model.addAttribute("totalProcessingRev", totalProcessingRev);
        model.addAttribute("totalRevenue", totalRevenue);
        model.addAttribute("frameRevPct", frameRevPct);
        // 列表页标准块指标：全量口径（今日 / 本周 / 库存 / AI 消耗）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("今日订单", todayOrders, "accent", "本周 " + weekOrders + " 单", ""),
                ListStats.stat("今日营收", String.format("¥%,.2f", todayRevenue), "ok",
                        "本周 " + String.format("¥%,.2f", weekRevenue), ""),
                ListStats.stat("库存预警", lowStock, lowStock > 0 ? "danger" : "warn", "库存低于 5 件的商品", ""),
                ListStats.stat("模型消耗", modelUsed, "", "AI 试戴 " + tryonUsed + " 次", "")));
        model.addAttribute("pageTitle", "数据报表");

        return "admin/store/report-dashboard";
    }
}