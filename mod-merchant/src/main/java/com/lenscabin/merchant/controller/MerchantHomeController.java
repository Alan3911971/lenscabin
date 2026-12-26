package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import java.util.*;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/merchant")
public class MerchantHomeController {


    // ===== 根路径处理 2026-08-04 =====
    // 之前 Spring Boot 6 对未匹配路径抛 NoResourceFoundException，被全局异常处理器返回 500 JSON
    // 改为 302 -> /merchant/board/fullscreen 体验一致
    @GetMapping("")
    public String rootRedirect(jakarta.servlet.http.HttpSession session) {
        if (session.getAttribute("merchantUser") != null) {
            // FACTORY_ADMIN 进商家数据大屏; 门店员工进所属门店大屏
            String role = (String) session.getAttribute("merchantRole");
            if ("FACTORY_ADMIN".equals(role)) {
                return "redirect:/merchant/board/fullscreen";
            } else {
                Long sid = (Long) session.getAttribute("storeId");
                if (sid != null) {
                    return "redirect:/merchant/stores/" + sid + "/fullscreen";
                }
                return "redirect:/merchant/board/fullscreen";
            }
        }
        return "redirect:/merchant/login";
    }

    @GetMapping("/")
    public String rootRedirectSlash(jakarta.servlet.http.HttpSession session) {
        return rootRedirect(session);
    }

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;
    private final WholesaleQuotaTryonRepository wTryonRepo;
    private final WholesaleQuotaModelRepository wModelRepo;
    private final MerchantWorkOrderRepository woRepo;
    private final MerchantMaterialRepository materialRepo;
    private final MerchantSalesOrderRepository salesOrderRepo;
    private final MerchantStoreShareController storeShareController;

    public MerchantHomeController(SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo,
                                  WholesaleQuotaTryonRepository wTryonRepo,
                                  WholesaleQuotaModelRepository wModelRepo,
                                  MerchantWorkOrderRepository woRepo,
                                  MerchantMaterialRepository materialRepo,
                                  MerchantSalesOrderRepository salesOrderRepo,
                                  MerchantStoreShareController storeShareController) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.woRepo = woRepo;
        this.materialRepo = materialRepo;
        this.salesOrderRepo = salesOrderRepo;
        this.storeShareController = storeShareController;
    }

    @GetMapping("/dashboard")
    public String dashboard() {
        // 2026-09-16: 删除控制台页面，直接进数据大屏
        return "redirect:/merchant/board/fullscreen";
    }

    // ===== 商家数据大屏（所有门店汇总）2026-09-16 =====
    @GetMapping("/board/fullscreen")
    public String boardFullscreen(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        /* 2026-12-02 二级分店数据隔离：大屏只统计当前账号可见门店。
           原来取 orderRepo.findAll() 全表，二级店主一登录就看到全平台单量与成交额。 */
        Set<Long> visibleStoreIds = MerchantOrderController.visibleStoreIds(storeRepo);
        List<Store> stores = storeRepo.findByFactoryId(factoryId).stream()
                .filter(s -> visibleStoreIds.contains(s.getId()))
                .collect(Collectors.toList());
        List<SpectacleOrder> allOrders = orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && visibleStoreIds.contains(o.getStoreId()))
                .collect(Collectors.toList());

        // 总览统计
        long totalOrders = allOrders.size();
        java.math.BigDecimal totalSales = allOrders.stream()
                .map(SpectacleOrder::getTotalAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        long paidOrders = allOrders.stream().filter(o -> "PAID".equals(o.getStatus())).count();
        long pendingOrders = allOrders.stream().filter(o -> "PENDING".equals(o.getStatus())).count();

        // 今日统计
        java.time.LocalDateTime todayStart = java.time.LocalDate.now().atStartOfDay();
        long todayOrders = allOrders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().isAfter(todayStart))
                .count();
        java.math.BigDecimal todaySales = allOrders.stream()
                .filter(o -> o.getCreatedAt() != null && o.getCreatedAt().isAfter(todayStart))
                .map(SpectacleOrder::getTotalAmount)
                .filter(Objects::nonNull)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);

        // 各门店业绩
        List<Map<String, Object>> storeStats = new ArrayList<>();
        for (Store store : stores) {
            List<SpectacleOrder> storeOrders = allOrders.stream()
                    .filter(o -> store.getId().equals(o.getStoreId()))
                    .collect(Collectors.toList());
            java.math.BigDecimal storeSales = storeOrders.stream()
                    .map(SpectacleOrder::getTotalAmount)
                    .filter(Objects::nonNull)
                    .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
            String percentage = "0%";
            if (totalSales != null && totalSales.compareTo(java.math.BigDecimal.ZERO) > 0) {
                double pct = storeSales.doubleValue() / totalSales.doubleValue() * 100;
                percentage = String.format("%.1f%%", pct);
            }
            Map<String, Object> stat = new LinkedHashMap<>();
            stat.put("name", store.getStoreName());
            stat.put("orders", storeOrders.size());
            stat.put("sales", storeSales);
            stat.put("percentage", percentage);
            storeStats.add(stat);
        }
        storeStats.sort((a, b) -> ((java.math.BigDecimal) b.get("sales")).compareTo((java.math.BigDecimal) a.get("sales")));

        model.addAttribute("storeCount", stores.size());
        model.addAttribute("totalOrders", totalOrders);
        model.addAttribute("totalSales", totalSales);
        model.addAttribute("paidOrders", paidOrders);
        model.addAttribute("pendingOrders", pendingOrders);
        model.addAttribute("todayOrders", todayOrders);
        model.addAttribute("todaySales", todaySales);
        model.addAttribute("storeStats", storeStats);
        model.addAttribute("pageTitle", "商家数据大屏");
        // 2026-12-26 二级店分成彻底并入本大屏「财务结算」tab：
        // 复用二级店分成页的取数与操作（同一 model 契约），异常不拖垮大屏主链路。
        try {
            storeShareController.populate(model);
        } catch (Exception e) {
            // 分成取数失败时面板显示空态，不让大屏整体 500
            model.addAttribute("shareLoadError", e.getMessage());
        }
        return "merchant-board-fullscreen";
    }
}
