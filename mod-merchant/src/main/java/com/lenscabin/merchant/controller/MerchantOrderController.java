package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.TryonRecord;
import com.lenscabin.common.repository.TryonRecordRepository;
import com.lenscabin.common.repository.PaymentRecordRepository;
import com.lenscabin.common.entity.PaymentRecord;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 订单管理
 */
@Controller
@RequestMapping("/merchant")
public class MerchantOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;
    private final TryonRecordRepository tryonRepo;
    private final PaymentRecordRepository paymentRepo;

    public MerchantOrderController(SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo,
                                  TryonRecordRepository tryonRepo,
                                  PaymentRecordRepository paymentRepo) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
        this.tryonRepo = tryonRepo;
        this.paymentRepo = paymentRepo;
    }
    /**
     * Shared filter logic for order list (used by orders() and exportOrders())
     */
    private List<SpectacleOrder> filterOrders(String orderType, String orderSource, String status,
            String channelType, String keyword, String startDate, String endDate) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = factoryId != null
                ? storeRepo.findByFactoryId(factoryId).stream().map(Store::getId).collect(Collectors.toSet())
                : Collections.emptySet();
        List<SpectacleOrder> list = orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                .collect(Collectors.toList());

        if (orderType != null && !orderType.isEmpty() && !"ALL".equals(orderType)) {
            list = list.stream().filter(o -> orderType.equals(o.getMarketingType())).collect(Collectors.toList());
        }
        if (orderSource != null && !orderSource.isEmpty()) {
            list = list.stream().filter(o -> orderSource.equals(o.getOrderSource())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if (channelType != null && !channelType.isEmpty()) {
            list = list.stream().filter(o -> channelType.equals(o.getChannelType())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o ->
                    (o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)) ||
                    (o.getConsumerName() != null && o.getConsumerName().toLowerCase().contains(kw)) ||
                    (o.getConsumerPhone() != null && o.getConsumerPhone().toLowerCase().contains(kw)))
                    .collect(Collectors.toList());
        }
        if (startDate != null && !startDate.isEmpty()) {
            java.time.LocalDateTime s = java.time.LocalDateTime.parse(startDate + "T00:00:00");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isBefore(s)).collect(Collectors.toList());
        }
        if (endDate != null && !endDate.isEmpty()) {
            java.time.LocalDateTime e = java.time.LocalDateTime.parse(endDate + "T23:59:59");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isAfter(e)).collect(Collectors.toList());
        }
        return list;
    }


    @GetMapping("/orders")
    public String orders(@RequestParam(required = false) String orderType,
                         @RequestParam(required = false) String orderSource,
                         @RequestParam(required = false) String status,
                         @RequestParam(required = false) String channelType,
                         @RequestParam(required = false) String subOrderType,
                         @RequestParam(required = false) String processingStatus,
                         @RequestParam(required = false) String lensType,
                         @RequestParam(required = false) String refractiveIndex,
                         @RequestParam(required = false) String hasPrescriptionService,
                         @RequestParam(required = false) String keyword,
                         @RequestParam(required = false) String startDate,
                         @RequestParam(required = false) String endDate,
                         @RequestParam(required = false) String groupStatus,
                         @RequestParam(required = false) String commissionStatus,
                         @RequestParam(defaultValue = "1") int page,
                         @RequestParam(defaultValue = "10") int size,
                         Model model) {
        List<SpectacleOrder> list = filterOrders(orderType, orderSource, status, channelType, keyword, startDate, endDate);
        // Extended filters not in shared method
        if (subOrderType != null && !subOrderType.isEmpty()) {
            list = list.stream().filter(o -> subOrderType.equals(o.getSubOrderType())).collect(Collectors.toList());
        }
        if (processingStatus != null && !processingStatus.isEmpty()) {
            list = list.stream().filter(o -> processingStatus.equals(o.getProcessingStatus())).collect(Collectors.toList());
        }
        if (hasPrescriptionService != null && !hasPrescriptionService.isEmpty()) {
            list = list.stream().filter(o -> hasPrescriptionService.equals(o.getHasPrescriptionService())).collect(Collectors.toList());
        }
        if (groupStatus != null && !groupStatus.isEmpty()) {
            list = list.stream().filter(o -> groupStatus.equals(o.getGroupStatus())).collect(Collectors.toList());
        }

        long total = list.size();
        int fromIndex = (page - 1) * size;
        if (fromIndex < 0) fromIndex = 0;
        List<SpectacleOrder> pageList = fromIndex >= list.size() ? Collections.emptyList() : list.subList(fromIndex, Math.min(fromIndex + size, list.size()));

        // Compute receiveStatus for each order
        for (SpectacleOrder o : pageList) {
            List<PaymentRecord> payments = paymentRepo.findByOrderIdOrderByCreatedAtDesc(o.getId());
            java.math.BigDecimal totalPaid = java.math.BigDecimal.ZERO;
            java.math.BigDecimal totalRefund = java.math.BigDecimal.ZERO;
            for (PaymentRecord p : payments) {
                if ("PAID".equals(p.getStatus()) && p.getAmount() != null) totalPaid = totalPaid.add(p.getAmount());
                if ("REFUNDED".equals(p.getStatus()) && p.getAmount() != null) totalRefund = totalRefund.add(p.getAmount());
            }
            java.math.BigDecimal orderTotal = o.getTotalAmount() != null ? o.getTotalAmount() : java.math.BigDecimal.ZERO;
            if (totalRefund.compareTo(orderTotal) >= 0 && orderTotal.compareTo(java.math.BigDecimal.ZERO) > 0) {
                o.setReceiveStatus("full_refund");
            } else if (totalRefund.compareTo(java.math.BigDecimal.ZERO) > 0) {
                o.setReceiveStatus("partial_refund");
            } else if (totalPaid.compareTo(orderTotal) >= 0) {
                o.setReceiveStatus("paid");
            } else if (totalPaid.compareTo(java.math.BigDecimal.ZERO) > 0) {
                o.setReceiveStatus("partial");
            } else {
                o.setReceiveStatus("pending");
            }
        }
        model.addAttribute("orders", pageList);
        model.addAttribute("total", total);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("totalPages", (int) Math.ceil((double) total / size));
        model.addAttribute("orderType", orderType);
        model.addAttribute("orderSource", orderSource);
        model.addAttribute("status", status);
        model.addAttribute("channelType", channelType);
        model.addAttribute("subOrderType", subOrderType);
        model.addAttribute("processingStatus", processingStatus);
        model.addAttribute("hasPrescriptionService", hasPrescriptionService);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("groupStatus", groupStatus);
        model.addAttribute("commissionStatus", commissionStatus);
        model.addAttribute("pageTitle", "订单管理");
        return "orders";
    }
    @GetMapping("/orders/{id}")
    public String orderDetail(@PathVariable Long id, Model model) {
        SpectacleOrder order = orderRepo.findById(id).orElse(null);
        if (order != null && order.getStoreId() != null) {
            storeRepo.findById(order.getStoreId()).ifPresent(store ->
                    model.addAttribute("storeName", store.getStoreName()));
        }
        // 关联试戴会话: 如果订单有 tryonRecordId，加载试戴记录
        if (order != null && order.getTryonRecordId() != null) {
            tryonRepo.findById(order.getTryonRecordId()).ifPresent(tr -> {
                model.addAttribute("tryonRecord", tr);
                model.addAttribute("tryonSourceName",
                    "ONLINE".equals(tr.getSource()) ? "线上试戴" :
                    "DEVICE".equals(tr.getSource()) ? "AI试戴机" : tr.getSource());
            });
        }
        // 订单来源标签
        if (order != null && order.getOrderSource() != null) {
            String srcLabel = switch (order.getOrderSource()) {
                case "ONLINE" -> "线上用户下单";
                case "GUIDE" -> "导购开单(页面手动)";
                case "AGENT" -> "Agent语音对话开单";
                default -> order.getOrderSource();
            };
            model.addAttribute("orderSourceLabel", srcLabel);
        }
        model.addAttribute("order", order);
        model.addAttribute("pageTitle", "订单详情");
        return "order-detail";
    }

    /**
     * 导出订单 Excel(含订单类型字段), 遵循当前全部筛选条件
     */
    @GetMapping("/orders/export")
    public void exportOrders(@RequestParam(required = false) String orderType,
                             @RequestParam(required = false) String status,
                             @RequestParam(required = false) String channelType,
                             @RequestParam(required = false) String keyword,
                             @RequestParam(required = false) String startDate,
                             @RequestParam(required = false) String endDate,
                             HttpServletResponse response) throws Exception {
        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=orders_export.csv");
        // BOM for Excel UTF-8
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("订单号,订单类型,订单来源,渠道,用户,手机号,商品,金额,状态,加工进度,试戴会话ID,试戴来源,操作员工,下单时间\n");

        List<SpectacleOrder> list = filterOrders(orderType, null, status, channelType, keyword, startDate, endDate);

        for (SpectacleOrder o : list) {
            String mt = o.getMarketingType();
            String typeLabel = (mt == null || mt.isEmpty() || "NONE".equals(mt)) ? "普通" : mt;
            writer.write(String.valueOf(o.getOrderNo()) + ",");
            writer.write(typeLabel + ",");
            writer.write(String.valueOf(o.getOrderSource() != null ? o.getOrderSource() : "") + ",");
            writer.write(String.valueOf(o.getChannelType() != null ? o.getChannelType() : "") + ",");
            writer.write(String.valueOf(o.getConsumerName() != null ? o.getConsumerName() : "") + ",");
            writer.write(String.valueOf(o.getConsumerPhone() != null ? o.getConsumerPhone() : "") + ",");
            writer.write(String.valueOf(o.getFrameName() != null ? o.getFrameName() : "") + ",");
            writer.write(String.valueOf(o.getTotalAmount() != null ? o.getTotalAmount() : "0") + ",");
            writer.write(String.valueOf(o.getStatus() != null ? o.getStatus() : "") + ",");
            writer.write(String.valueOf(o.getProcessingStatus() != null ? o.getProcessingStatus() : "") + ",");
            writer.write(String.valueOf(o.getTryonRecordId() != null ? o.getTryonRecordId() : "") + ",");
            writer.write(String.valueOf(o.getMarketingType() != null ? o.getMarketingType() : "") + ",");
            writer.write(String.valueOf(o.getStaffName() != null ? o.getStaffName() : "") + ",");
            writer.write(String.valueOf(o.getCreatedAt() != null ? o.getCreatedAt() : "") + "\n");
        }
        writer.flush();
    }

    @PostMapping("/orders/status/{id}")
    public String updateOrderStatus(@PathVariable Long id,
                                    @RequestParam String status,
                                    RedirectAttributes ra) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        if (o != null) {
            o.setStatus(status);
            // 自动设置对应状态的时间戳
            if ("PRODUCING".equals(status) && o.getSubmittedAt() == null) {
                o.setSubmittedAt(LocalDateTime.now());
            } else if ("ARRIVED".equals(status)) {
                o.setArrivedAt(LocalDateTime.now());
            } else if ("PICKED_UP".equals(status)) {
                o.setPickedUpAt(LocalDateTime.now());
            } else if ("SHIPPED".equals(status) && o.getSubmittedAt() == null) {
                o.setSubmittedAt(LocalDateTime.now());
            }
            orderRepo.save(o);
        }
        ra.addFlashAttribute("success", "订单状态已更新");
        return "redirect:/merchant/orders";
    }

    // ====== 生产管理 ======

    /**
     * 生产看板 — 按门店/按状态汇总、按产品聚合生产量
     */
    @GetMapping("/production")
    public String production(Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = getStoreIds(factoryId);
        List<SpectacleOrder> allOrders = getFactoryOrders(factoryId);

        // 1. 按状态统计
        Map<String, Long> statusStats = new LinkedHashMap<>();
        for (String s : List.of("PENDING", "PRODUCING", "SHIPPED", "ARRIVED", "PICKED_UP", "CANCELLED")) {
            long count = allOrders.stream().filter(o -> s.equals(o.getStatus())).count();
            if (count > 0) statusStats.put(s, count);
        }
        long totalPending = allOrders.stream().filter(o -> "PENDING".equals(o.getStatus())).count();

        // 2. 按门店汇总
        List<Map<String, Object>> storeStats = new ArrayList<>();
        Map<Long, String> storeNames = storeRepo.findAllById(storeIds).stream()
                .collect(Collectors.toMap(Store::getId, Store::getStoreName));
        for (Long sid : storeIds) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("storeName", storeNames.getOrDefault(sid, "门店#" + sid));
            s.put("total", allOrders.stream().filter(o -> sid.equals(o.getStoreId())).count());
            s.put("pending", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "PENDING".equals(o.getStatus())).count());
            s.put("producing", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "PRODUCING".equals(o.getStatus())).count());
            s.put("shipped", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "SHIPPED".equals(o.getStatus())).count());
            s.put("arrived", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "ARRIVED".equals(o.getStatus())).count());
            s.put("pickedUp", allOrders.stream().filter(o -> sid.equals(o.getStoreId()) && "PICKED_UP".equals(o.getStatus())).count());
            storeStats.add(s);
        }

        // 3. 按镜架汇总待生产订单
        Map<String, Long> frameSummary = allOrders.stream()
                .filter(o -> "PENDING".equals(o.getStatus()) || "PRODUCING".equals(o.getStatus()))
                .filter(o -> o.getFrameName() != null)
                .collect(Collectors.groupingBy(SpectacleOrder::getFrameName, Collectors.counting()));

        // 4. 按镜片汇总待生产订单
        Map<String, Long> lensSummary = allOrders.stream()
                .filter(o -> "PENDING".equals(o.getStatus()) || "PRODUCING".equals(o.getStatus()))
                .filter(o -> o.getLensName() != null)
                .collect(Collectors.groupingBy(SpectacleOrder::getLensName, Collectors.counting()));

        // 5. 待处理订单列表（PENDING状态）
        List<SpectacleOrder> pendingOrders = allOrders.stream()
                .filter(o -> "PENDING".equals(o.getStatus()))
                .sorted(Comparator.comparing(SpectacleOrder::getCreatedAt, Comparator.nullsLast(Comparator.reverseOrder())))
                .collect(Collectors.toList());

        model.addAttribute("totalOrders", allOrders.size());
        model.addAttribute("totalPending", totalPending);
        model.addAttribute("statusStats", statusStats);
        model.addAttribute("storeStats", storeStats);
        model.addAttribute("frameSummary", frameSummary);
        model.addAttribute("lensSummary", lensSummary);
        model.addAttribute("pendingOrders", pendingOrders);
        model.addAttribute("pageTitle", "生产管理");
        return "production";
    }

    /**
     * 批量更新订单状态 — 选中多个订单统一推进
     */
    @PostMapping("/production/batch-status")
    public String batchUpdateStatus(@RequestParam List<Long> orderIds,
                                    @RequestParam String status,
                                    RedirectAttributes ra) {
        if (orderIds == null || orderIds.isEmpty()) {
            ra.addFlashAttribute("error", "请选择订单");
            return "redirect:/merchant/production";
        }
        int count = 0;
        for (Long id : orderIds) {
            SpectacleOrder o = orderRepo.findById(id).orElse(null);
            if (o != null) {
                o.setStatus(status);
                if ("PRODUCING".equals(status) && o.getSubmittedAt() == null)
                    o.setSubmittedAt(LocalDateTime.now());
                else if ("SHIPPED".equals(status) && o.getSubmittedAt() == null)
                    o.setSubmittedAt(LocalDateTime.now());
                else if ("ARRIVED".equals(status))
                    o.setArrivedAt(LocalDateTime.now());
                else if ("PICKED_UP".equals(status))
                    o.setPickedUpAt(LocalDateTime.now());
                orderRepo.save(o);
                count++;
            }
        }
        ra.addFlashAttribute("success", "已更新 " + count + " 个订单状态为 " + getStatusText(status));
        return "redirect:/merchant/production";
    }

    // ====== 辅助方法 ======

    private Set<Long> getStoreIds(Long factoryId) {
        if (factoryId == null) return Collections.emptySet();
        return storeRepo.findByFactoryId(factoryId).stream()
                .map(Store::getId).collect(Collectors.toSet());
    }


    // ========== 营销订单路由已废弃 ==========
    // 拼团/秒杀/裂变订单已合并到 /orders 统一查询, 旧路由删除
    // 营销活动管理(拼团活动/秒杀活动)接口保留, 仅删除订单页面路由

    private List<SpectacleOrder> getFactoryOrders(Long factoryId) {
        Set<Long> storeIds = getStoreIds(factoryId);
        if (storeIds.isEmpty()) return List.of();
        return orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                .collect(Collectors.toList());
    }

    private String getStatusText(String status) {
        return switch (status) {
            case "PENDING" -> "待处理";
            case "PRODUCING" -> "生产中";
            case "SHIPPED" -> "已发货";
            case "ARRIVED" -> "已到店";
            case "PICKED_UP" -> "已取镜";
            case "CANCELLED" -> "已取消";
            default -> status;
        };
    }
}




