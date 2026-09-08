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
    // 改为 302 -> /merchant/dashboard 体验一致
    @GetMapping("")
    public String rootRedirect(jakarta.servlet.http.HttpSession session) {
        if (session.getAttribute("merchantUser") != null) {
            // 默认进全渠道运营控制大屏: FACTORY_ADMIN 取首家门店; 门店员工取所属门店
            String role = (String) session.getAttribute("merchantRole");
            if ("FACTORY_ADMIN".equals(role)) {
                Long factoryId = MerchantSessionUtils.currentFactoryId();
                if (factoryId != null) {
                    List<Store> stores = storeRepo.findByFactoryIdOrderByStoreNameAsc(factoryId);
                    if (stores != null && !stores.isEmpty()) {
                        return "redirect:/merchant/stores/" + stores.get(0).getId() + "/fullscreen";
                    }
                }
                return "redirect:/merchant/dashboard";
            } else {
                Long sid = (Long) session.getAttribute("storeId");
                if (sid != null) {
                    return "redirect:/merchant/stores/" + sid + "/fullscreen";
                }
                return "redirect:/merchant/dashboard";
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

    public MerchantHomeController(SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo,
                                  WholesaleQuotaTryonRepository wTryonRepo,
                                  WholesaleQuotaModelRepository wModelRepo,
                                  MerchantWorkOrderRepository woRepo,
                                  MerchantMaterialRepository materialRepo,
                                  MerchantSalesOrderRepository salesOrderRepo) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
        this.wTryonRepo = wTryonRepo;
        this.wModelRepo = wModelRepo;
        this.woRepo = woRepo;
        this.materialRepo = materialRepo;
        this.salesOrderRepo = salesOrderRepo;
    }

    @GetMapping("/dashboard")
    public String dashboard(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        long storeCount = storeRepo.findByFactoryId(factoryId).size();
        WholesaleQuotaTryon wqt = wTryonRepo.findByFactoryId(factoryId)
                .orElse(new WholesaleQuotaTryon());
        WholesaleQuotaModel wqm = wModelRepo.findByFactoryId(factoryId)
                .orElse(new WholesaleQuotaModel());

        // ─── 门店订单统计 ───
        var allOrders = orderRepo.findAll();
        Map<String, Long> statusCount = new LinkedHashMap<>();
        for (SpectacleOrder o : allOrders) {
            String s = o.getStatus() != null ? o.getStatus() : "UNKNOWN";
            statusCount.merge(s, 1L, Long::sum);
        }
        List<SpectacleOrder> recentOrders = allOrders.stream()
                .sorted(Comparator.comparing(SpectacleOrder::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .limit(10).collect(Collectors.toList());
        var stores = storeRepo.findByFactoryId(factoryId);

        // ─── ERP 生产统计 ───
        List<MerchantWorkOrder> wos = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        long pendingWo = wos.stream().filter(w -> "PENDING".equals(w.getStatus())).count();
        long inProcessWo = wos.stream().filter(w -> "IN_PROCESS".equals(w.getStatus())).count();
        long completedWo = wos.stream().filter(w -> "COMPLETED".equals(w.getStatus())).count();
        int totalDefective = wos.stream().mapToInt(MerchantWorkOrder::getDefectiveQty).sum();

        // ─── 物料库存统计 ───
        List<MerchantMaterial> mats = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
        long lowStockCount = mats.stream().filter(m -> m.getCurrentStock() <= m.getMinStock()).count();
        int totalStock = mats.stream().mapToInt(MerchantMaterial::getCurrentStock).sum();

        // ─── 告警汇总 ───
        List<Map<String, String>> alerts = new ArrayList<>();
        // 低库存告警
        for (MerchantMaterial m : mats) {
            if (m.getCurrentStock() <= m.getMinStock() && m.getMinStock() > 0) {
                Map<String, String> a = new LinkedHashMap<>();
                a.put("type", "danger"); a.put("icon", "fa-exclamation-triangle");
                a.put("msg", "物料 [" + m.getMaterialName() + "] 库存不足: " + m.getCurrentStock() + "/" + m.getMinStock());
                a.put("link", "/merchant/erp/materials");
                alerts.add(a);
            }
        }
        // 待排产工单告警
        if (pendingWo > 0) {
            Map<String, String> a = new LinkedHashMap<>();
            a.put("type", "warning"); a.put("icon", "fa-clock");
            a.put("msg", pendingWo + " 个工单待排产");
            a.put("link", "/merchant/erp/work-orders?status=PENDING");
            alerts.add(a);
        }
        // 待报价订单告警
        List<MerchantSalesOrder> quotingOrders = salesOrderRepo.findByFactoryIdAndStatusOrderByCreatedAtDesc(factoryId, "QUOTING");
        if (!quotingOrders.isEmpty()) {
            Map<String, String> a = new LinkedHashMap<>();
            a.put("type", "info"); a.put("icon", "fa-file-invoice");
            a.put("msg", quotingOrders.size() + " 个销售订单待报价审核");
            a.put("link", "/merchant/erp/orders?status=QUOTING");
            alerts.add(a);
        }

        model.addAttribute("alerts", alerts);

        // ─── 销售订单统计 ───
        List<MerchantSalesOrder> sos = salesOrderRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        long quotingCount = sos.stream().filter(s -> "QUOTING".equals(s.getStatus())).count();
        long inProductionCount = sos.stream().filter(s -> "IN_PRODUCTION".equals(s.getStatus())).count();

        model.addAttribute("storeCount", storeCount);
        model.addAttribute("orderCount", allOrders.size());
        model.addAttribute("tryonBalance", wqt.getBalance());
        model.addAttribute("modelBalance", wqm.getBalance());
        model.addAttribute("statusCount", statusCount);
        model.addAttribute("recentOrders", recentOrders);
        model.addAttribute("stores", stores);

        // ERP stats
        model.addAttribute("pendingWo", pendingWo);
        model.addAttribute("inProcessWo", inProcessWo);
        model.addAttribute("completedWo", completedWo);
        model.addAttribute("totalDefective", totalDefective);
        model.addAttribute("totalWo", wos.size());
        model.addAttribute("lowStockCount", lowStockCount);
        model.addAttribute("totalStock", totalStock);
        model.addAttribute("quotingCount", quotingCount);
        model.addAttribute("inProductionCount", inProductionCount);
        model.addAttribute("pageTitle", "控制台");
        return "dashboard";
    }
}
