package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 加工管理
 */
@Controller
@RequestMapping("/merchant")
public class MerchantProcessingController {

    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;

    public MerchantProcessingController(SpectacleOrderRepository orderRepo,
                                        StoreRepository storeRepo) {
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
    }

    /**
     * 加工状态枚举与进度映射
     */
    private static final Map<String, Integer> PROCESSING_STATUS_PROGRESS = new LinkedHashMap<>();
    static {
        PROCESSING_STATUS_PROGRESS.put("PRESCRIPTION_PENDING", 10);  // 待确认处方
        PROCESSING_STATUS_PROGRESS.put("PENDING", 20);                // 待加工
        PROCESSING_STATUS_PROGRESS.put("PROCESSING", 50);             // 加工中
        PROCESSING_STATUS_PROGRESS.put("QC", 80);                     // 质检完成
        PROCESSING_STATUS_PROGRESS.put("READY", 100);                 // 待取货
    }

    /**
     * 加工订单列表
     */
    @GetMapping("/processing")
    public String processing(@RequestParam(required = false) String processingStatus,
                            @RequestParam(required = false) String status,
                            @RequestParam(required = false) String keyword,
                            @RequestParam(required = false) String startDate,
                            @RequestParam(required = false) String endDate,
                            @RequestParam(defaultValue = "1") int page,
                            @RequestParam(defaultValue = "20") int size,
                            Model model) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = factoryId != null
                ? storeRepo.findByFactoryId(factoryId).stream().map(Store::getId).collect(Collectors.toSet())
                : Collections.emptySet();

        // 查询所有订单，在内存中过滤（数据量大时需改为数据库查询）
        List<SpectacleOrder> list = orderRepo.findAll().stream()
                .filter(o -> o.getStoreId() != null && storeIds.contains(o.getStoreId()))
                .collect(Collectors.toList());

        // 按加工状态筛选
        if (processingStatus != null && !processingStatus.isEmpty() && !"ALL".equals(processingStatus)) {
            list = list.stream().filter(o -> processingStatus.equals(o.getProcessingStatus())).collect(Collectors.toList());
        }

        // 按订单状态筛选
        if (status != null && !status.isEmpty() && !"ALL".equals(status)) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }

        // 关键词搜索
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o ->
                    (o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)) ||
                    (o.getConsumerName() != null && o.getConsumerName().toLowerCase().contains(kw)) ||
                    (o.getConsumerPhone() != null && o.getConsumerPhone().toLowerCase().contains(kw)) ||
                    (o.getFrameName() != null && o.getFrameName().toLowerCase().contains(kw)) ||
                    (o.getLensName() != null && o.getLensName().toLowerCase().contains(kw)))
                    .collect(Collectors.toList());
        }

        // 日期范围筛选
        if (startDate != null && !startDate.isEmpty()) {
            LocalDateTime s = LocalDateTime.parse(startDate + "T00:00:00");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isBefore(s)).collect(Collectors.toList());
        }
        if (endDate != null && !endDate.isEmpty()) {
            LocalDateTime e = LocalDateTime.parse(endDate + "T23:59:59");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isAfter(e)).collect(Collectors.toList());
        }

        // 按创建时间倒序排序
        list.sort((a, b) -> {
            if (a.getCreatedAt() == null && b.getCreatedAt() == null) return 0;
            if (a.getCreatedAt() == null) return 1;
            if (b.getCreatedAt() == null) return -1;
            return b.getCreatedAt().compareTo(a.getCreatedAt());
        });

        // 计算统计数据
        long pendingCount = list.stream().filter(o -> "PENDING".equals(o.getProcessingStatus())).count();
        long processingCount = list.stream().filter(o -> "PROCESSING".equals(o.getProcessingStatus())).count();
        long qcCount = list.stream().filter(o -> "QC".equals(o.getProcessingStatus())).count();
        long readyCount = list.stream().filter(o -> "READY".equals(o.getProcessingStatus())).count();

        // 分页
        long total = list.size();
        int fromIndex = (page - 1) * size;
        if (fromIndex < 0) fromIndex = 0;
        List<SpectacleOrder> pageList = fromIndex >= list.size() ? Collections.emptyList() : list.subList(fromIndex, Math.min(fromIndex + size, list.size()));

        model.addAttribute("orders", pageList);
        model.addAttribute("total", total);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("processingCount", processingCount);
        model.addAttribute("qcCount", qcCount);
        model.addAttribute("readyCount", readyCount);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("totalPages", (int) Math.ceil((double) total / size));
        model.addAttribute("processingStatus", processingStatus);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("processingStatuses", PROCESSING_STATUS_PROGRESS.keySet());
        model.addAttribute("pageTitle", "加工管理");

        return "processing";
    }

    /**
     * 更新加工状态
     */
    @PostMapping("/processing/update-status")
    @Transactional
    public String updateProcessingStatus(@RequestParam Long orderId,
                                         @RequestParam String processingStatus,
                                         @RequestParam(required = false) String processingNote,
                                         RedirectAttributes redirectAttributes) {
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            redirectAttributes.addFlashAttribute("error", "订单不存在");
            return "redirect:/merchant/processing";
        }

        // 更新加工状态
        order.setProcessingStatus(processingStatus);
        order.setProcessingProgress(PROCESSING_STATUS_PROGRESS.getOrDefault(processingStatus, 0));
        order.setProcessingNode(processingStatus);
        order.setUpdatedAt(LocalDateTime.now());

        // 如果加工状态变为"待取货"，自动更新订单状态为"待发货/待取货"
        if ("READY".equals(processingStatus)) {
            order.setProcessingEndAt(LocalDateTime.now());
            if (order.getStatus() == null || "PROCESSING".equals(order.getStatus())) {
                order.setStatus("PENDING_DELIVERY");
            }
        } else if ("PROCESSING".equals(processingStatus)) {
            order.setProcessingStartAt(LocalDateTime.now());
        }

        orderRepo.save(order);

        redirectAttributes.addFlashAttribute("success", "加工状态更新成功");
        return "redirect:/merchant/processing";
    }

    /**
     * 异常处理方法，捕获所有异常并返回详细的错误信息
     */
    @ExceptionHandler(Exception.class)
    @ResponseBody
    public String handleException(Exception e) {
        StringBuilder sb = new StringBuilder();
        sb.append("Exception: ").append(e.getClass().getName()).append("\n");
        sb.append("Message: ").append(e.getMessage()).append("\n");
        sb.append("StackTrace:\n");
        for (StackTraceElement element : e.getStackTrace()) {
            sb.append("  at ").append(element.toString()).append("\n");
        }
        return sb.toString();
    }
}
