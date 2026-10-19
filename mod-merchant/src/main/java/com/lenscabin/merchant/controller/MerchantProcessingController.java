package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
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

        // 加工工时统计（已完成加工的订单）
        List<SpectacleOrder> completedProcessing = list.stream()
                .filter(o -> o.getProcessingStartAt() != null && o.getProcessingEndAt() != null)
                .collect(Collectors.toList());
        long totalProcessingMinutes = 0;
        for (SpectacleOrder o : completedProcessing) {
            long minutes = java.time.Duration.between(o.getProcessingStartAt(), o.getProcessingEndAt()).toMinutes();
            totalProcessingMinutes += minutes;
        }
        long avgProcessingMinutes = completedProcessing.isEmpty() ? 0 : totalProcessingMinutes / completedProcessing.size();
        long avgProcessingHours = avgProcessingMinutes / 60;
        long avgProcessingRemainMinutes = avgProcessingMinutes % 60;

        // 加工人员绩效统计
        Map<String, Long> processorCountMap = new HashMap<>();
        Map<String, Long> processorMinutesMap = new HashMap<>();
        for (SpectacleOrder o : completedProcessing) {
            String processor = o.getProcessorName() != null ? o.getProcessorName() : "未分配";
            processorCountMap.merge(processor, 1L, Long::sum);
            long minutes = java.time.Duration.between(o.getProcessingStartAt(), o.getProcessingEndAt()).toMinutes();
            processorMinutesMap.merge(processor, minutes, Long::sum);
        }
        // 按加工数量排序
        List<Map.Entry<String, Long>> processorRanking = processorCountMap.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .collect(Collectors.toList());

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
        model.addAttribute("completedProcessingCount", completedProcessing.size());
        model.addAttribute("totalProcessingMinutes", totalProcessingMinutes);
        model.addAttribute("avgProcessingHours", avgProcessingHours);
        model.addAttribute("avgProcessingRemainMinutes", avgProcessingRemainMinutes);
        model.addAttribute("processorRanking", processorRanking);
        model.addAttribute("processorMinutesMap", processorMinutesMap);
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
     * 导出加工订单数据 Excel(CSV), 遵循当前全部筛选条件
     */
    @GetMapping("/processing/export")
    public void exportProcessing(@RequestParam(required = false) String processingStatus,
                                 @RequestParam(required = false) String status,
                                 @RequestParam(required = false) String keyword,
                                 @RequestParam(required = false) String startDate,
                                 @RequestParam(required = false) String endDate,
                                 HttpServletResponse response) throws Exception {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        Set<Long> storeIds = factoryId != null
                ? storeRepo.findByFactoryId(factoryId).stream().map(Store::getId).collect(Collectors.toSet())
                : Collections.emptySet();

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

        response.setContentType("text/csv; charset=UTF-8");
        response.setHeader("Content-Disposition", "attachment; filename=processing_export.csv");
        PrintWriter writer = new PrintWriter(new java.io.OutputStreamWriter(response.getOutputStream(), "UTF-8"));
        writer.write("\uFEFF");
        writer.write("订单号,客户姓名,客户电话,镜框,镜片,左眼度数,右眼度数,加工状态,加工进度,订单状态,加工师,开始时间,完成时间,下单时间\n");

        for (SpectacleOrder o : list) {
            writer.write(String.valueOf(o.getOrderNo() != null ? o.getOrderNo() : "") + ",");
            writer.write(String.valueOf(o.getConsumerName() != null ? o.getConsumerName() : "") + ",");
            writer.write(String.valueOf(o.getConsumerPhone() != null ? o.getConsumerPhone() : "") + ",");
            writer.write(String.valueOf(o.getFrameName() != null ? o.getFrameName() : "") + ",");
            writer.write(String.valueOf(o.getLensName() != null ? o.getLensName() : "") + ",");
            writer.write(String.valueOf(o.getLeftSph() != null ? o.getLeftSph() : "") + ",");
            writer.write(String.valueOf(o.getRightSph() != null ? o.getRightSph() : "") + ",");
            writer.write(String.valueOf(o.getProcessingStatus() != null ? o.getProcessingStatus() : "") + ",");
            writer.write(String.valueOf(o.getProcessingProgress() != null ? o.getProcessingProgress() : "0") + ",");
            writer.write(String.valueOf(o.getStatus() != null ? o.getStatus() : "") + ",");
            writer.write(String.valueOf(o.getProcessorName() != null ? o.getProcessorName() : "") + ",");
            writer.write(String.valueOf(o.getProcessingStartAt() != null ? o.getProcessingStartAt() : "") + ",");
            writer.write(String.valueOf(o.getProcessingEndAt() != null ? o.getProcessingEndAt() : "") + ",");
            writer.write(String.valueOf(o.getCreatedAt() != null ? o.getCreatedAt() : "") + "\n");
        }
        writer.flush();
    }

    /**
     * 更新加工状态
     */
    @PostMapping("/processing/update-status")
    @Transactional
    public String updateProcessingStatus(@RequestParam Long orderId,
                                         @RequestParam String processingStatus,
                                         @RequestParam(required = false) String processingNote,
                                         @RequestParam(required = false) String processorName,
                                         @RequestParam(required = false) Long processorStaffId,
                                         @RequestParam(required = false) String processWage,
                                         RedirectAttributes redirectAttributes) {
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        if (order == null) {
            redirectAttributes.addFlashAttribute("error", "订单不存在");
            return "redirect:/merchant/processing";
        }

        // ================= 第一步：全部校验，不碰实体 =================
        // ★ 关键：@Transactional 默认只对**抛异常**回滚，方法里 `return` 走的是正常提交路径。
        // 所以校验必须全部做完再赋值 —— 否则「工费填错」这种 return 会把
        // 「加工人已改成王师傅」一起提交进去（半落库，2026-10-17 实测踩到）。
        String newProcessorName = null;
        if (processorName != null && !processorName.trim().isEmpty()) {
            newProcessorName = processorName.trim();
            // 演示数据拦截：库里唯一那条工厂是 Demo眼镜工厂，不能当加工人/外包方存进来
            if (newProcessorName.indexOf("Demo眼镜工厂") > -1) {
                redirectAttributes.addFlashAttribute("error", "「Demo眼镜工厂」是系统演示数据，不是真实加工方");
                return "redirect:/merchant/processing";
            }
        }

        java.math.BigDecimal newProcessWage = null;
        if (processWage != null && !processWage.trim().isEmpty()) {
            try {
                newProcessWage = new java.math.BigDecimal(processWage.trim());
            } catch (NumberFormatException nfe) {
                redirectAttributes.addFlashAttribute("error", "工费填的不是数字：" + processWage);
                return "redirect:/merchant/processing";
            }
            if (newProcessWage.compareTo(java.math.BigDecimal.ZERO) < 0) {
                redirectAttributes.addFlashAttribute("error", "工费不能是负数：" + processWage);
                return "redirect:/merchant/processing";
            }
        }

        // ================= 第二步：校验全过，统一赋值 =================
        order.setProcessingStatus(processingStatus);
        order.setProcessingProgress(PROCESSING_STATUS_PROGRESS.getOrDefault(processingStatus, 0));
        order.setProcessingNode(processingStatus);
        order.setUpdatedAt(LocalDateTime.now());

        // 只在显式传了非空值时才覆盖，避免不传就把已填的加工人清空
        if (newProcessorName != null) {
            order.setProcessorName(newProcessorName);
        }
        if (processorStaffId != null) {
            order.setProcessorStaffId(processorStaffId);
        }
        if (newProcessWage != null) {
            order.setProcessWage(newProcessWage);
        }

        // 如果加工状态变为"待取货"，自动更新订单状态为"待发货/待取货"
        if ("READY".equals(processingStatus)) {
            order.setProcessingEndAt(LocalDateTime.now());
            // ★ 2026-10-20 修：原来只放行 null / PROCESSING 两种，
            //   但 App 开单产生的单 status 是 PENDING(待收费)，加工完也不转状态
            //   → 永久卡在中间态，App /ship 永远报「不是待交付，不能发货」，
            //   实测 E2E 全生命周期卡死在这里（加工状态 READY/100% 但发不了货）。
            //   现补齐已付款链路上的中间态：PAID / PENDING_PROCESS 都算"可交付"。
            //   ★ 注意：PENDING（未收款）**故意不放行** —— 未付款不许发货，
            //   所以这种单加工完仍留在 PENDING，/ship 会如实拦下，属预期行为。
            String st = order.getStatus();
            if (st == null || "PROCESSING".equals(st)
                    || "PAID".equals(st) || "PENDING_PROCESS".equals(st)) {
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
