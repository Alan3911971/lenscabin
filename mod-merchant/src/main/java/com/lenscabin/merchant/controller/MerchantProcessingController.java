package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletResponse;
import java.io.PrintWriter;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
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

    /** 聚合统计用（只读） */
    @jakarta.persistence.PersistenceContext
    private jakarta.persistence.EntityManager em;

    /**
     * 当前后台账号可见的门店集合（工厂管理员看本厂全部门店）。
     *
     * <p>2026-11-09：加工台原来用 {@code orderRepo.findAll()} 把整张订单表读进内存再过滤，
     * 与订单管理页同属最重的假分页。现在改为条件下推 + 数据库分页。
     */
    static Set<Long> visibleStoreIds(StoreRepository storeRepo) {
        // 2026-12-02 与订单列表保持同一口径：二级分店只看自己，母店/厂商管理员看旗下全部门店
        return MerchantOrderController.visibleStoreIds(storeRepo);
    }

    /** LIKE 里的 % 与 _ 要转义，否则搜「_」会变成通配符（原 contains 是字面匹配） */
    private static String escapeLike(String s) {
        return s.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_");
    }

    /**
     * 加工台筛选条件：列表、导出、统计三处共用，避免各写一遍内存过滤导致口径漂移。
     */
    static Specification<SpectacleOrder> processingSpec(Set<Long> storeIds,
            String processingStatus, String status, String keyword, String startDate, String endDate) {
        return (root, q, cb) -> {
            List<jakarta.persistence.criteria.Predicate> ps = new ArrayList<>();
            ps.add(storeIds.isEmpty() ? cb.disjunction() : root.get("storeId").in(storeIds));
            if (processingStatus != null && !processingStatus.isEmpty() && !"ALL".equals(processingStatus)) {
                ps.add(cb.equal(root.get("processingStatus"), processingStatus));
            }
            if (status != null && !status.isEmpty() && !"ALL".equals(status)) {
                ps.add(cb.equal(root.get("status"), status));
            }
            if (keyword != null && !keyword.isEmpty()) {
                String like = "%" + escapeLike(keyword.trim().toLowerCase()) + "%";
                ps.add(cb.or(
                        cb.like(cb.lower(root.get("orderNo")), like, '\\'),
                        cb.like(cb.lower(root.get("consumerName")), like, '\\'),
                        cb.like(cb.lower(root.get("consumerPhone")), like, '\\'),
                        cb.like(cb.lower(root.get("frameName")), like, '\\'),
                        cb.like(cb.lower(root.get("lensName")), like, '\\')));
            }
            if (startDate != null && !startDate.isEmpty()) {
                ps.add(cb.greaterThanOrEqualTo(root.<LocalDateTime>get("createdAt"),
                        LocalDateTime.parse(startDate + "T00:00:00")));
            }
            if (endDate != null && !endDate.isEmpty()) {
                ps.add(cb.lessThanOrEqualTo(root.<LocalDateTime>get("createdAt"),
                        LocalDateTime.parse(endDate + "T23:59:59")));
            }
            return cb.and(ps.toArray(new jakarta.persistence.criteria.Predicate[0]));
        };
    }

    /** 投影列的时间类型兜底：不同方言/驱动下可能是 LocalDateTime 或 Timestamp */
    private static LocalDateTime toLocalDateTime(Object v) {
        if (v instanceof LocalDateTime ldt) return ldt;
        if (v instanceof java.sql.Timestamp ts) return ts.toLocalDateTime();
        throw new IllegalStateException("无法转换为 LocalDateTime: " + (v == null ? "null" : v.getClass()));
    }

    /** 加工台统计结果（状态计数在库内聚合，工时按窄投影回算） */
    static final class ProcessingStats {
        final Map<String, Long> statusCounts = new HashMap<>();
        long completedCount;
        long totalMinutes;
        final Map<String, Long> minutesMap = new LinkedHashMap<>();
        List<Map.Entry<String, Long>> ranking = List.of();
    }

    /**
     * 统计加工台顶部数据。
     *
     * <p>状态计数（待加工/加工中/质检/待取货）压成一条 {@code GROUP BY processing_status}，
     * 不再把订单实体整表拉回 JVM。
     *
     * <p>工时为什么仍回到 Java 算：MySQL 里是 {@code TIMESTAMPDIFF(MINUTE, a, b)}，
     * 但 Criteria 的 {@code function()} 只能把单位写成字符串字面量（{@code 'MINUTE'}），
     * 实测在 MySQL 5.7 上直接报 1064 语法错误（单位必须是关键字，不能带引号）。
     * 因此只投影三列（开始/结束/加工师）再按原来的 {@code Duration.toMinutes()} 累加，
     * 保证与旧口径逐行一致（每行先截断到分钟再求和，与 SUM(秒)/60 结果并不等价）。
     */
    static ProcessingStats processingStats(jakarta.persistence.EntityManager em, Specification<SpectacleOrder> spec) {
        jakarta.persistence.criteria.CriteriaBuilder cb = em.getCriteriaBuilder();
        ProcessingStats out = new ProcessingStats();

        // ① 加工状态分布
        jakarta.persistence.criteria.CriteriaQuery<Object[]> cq = cb.createQuery(Object[].class);
        jakarta.persistence.criteria.Root<SpectacleOrder> root = cq.from(SpectacleOrder.class);
        jakarta.persistence.criteria.Predicate p = spec.toPredicate(root, cq, cb);
        cq.multiselect(root.get("processingStatus"), cb.count(root));
        if (p != null) cq.where(p);
        cq.groupBy(root.get("processingStatus"));
        for (Object[] row : em.createQuery(cq).getResultList()) {
            if (row[0] != null) out.statusCounts.put((String) row[0], ((Number) row[1]).longValue());
        }

        // ② 已完成加工的工时（窄投影，只有这两列非空的单才参与）
        jakarta.persistence.criteria.CriteriaQuery<Object[]> cq2 = cb.createQuery(Object[].class);
        jakarta.persistence.criteria.Root<SpectacleOrder> root2 = cq2.from(SpectacleOrder.class);
        jakarta.persistence.criteria.Predicate p2 = spec.toPredicate(root2, cq2, cb);
        jakarta.persistence.criteria.Predicate completed = cb.and(
                cb.isNotNull(root2.get("processingStartAt")),
                cb.isNotNull(root2.get("processingEndAt")));
        cq2.multiselect(root2.get("processingStartAt"), root2.get("processingEndAt"), root2.get("processorName"));
        cq2.where(p2 == null ? completed : cb.and(p2, completed));

        Map<String, Long> processorCountMap = new HashMap<>();
        for (Object[] row : em.createQuery(cq2).getResultList()) {
            LocalDateTime startAt = toLocalDateTime(row[0]);
            LocalDateTime endAt = toLocalDateTime(row[1]);
            String processor = row[2] != null ? (String) row[2] : "未分配";
            long minutes = java.time.Duration.between(startAt, endAt).toMinutes();
            out.totalMinutes += minutes;
            out.completedCount++;
            processorCountMap.merge(processor, 1L, Long::sum);
            out.minutesMap.merge(processor, minutes, Long::sum);
        }
        // 按加工数量排序（与原实现一致：数量相同保持插入顺序）
        out.ranking = processorCountMap.entrySet().stream()
                .sorted(Map.Entry.<String, Long>comparingByValue().reversed())
                .collect(Collectors.toList());
        return out;
    }

    /**
     * 加工状态枚举与进度映射
     */
    private static final Map<String, Integer> PROCESSING_STATUS_PROGRESS = new LinkedHashMap<>();
    static {
        PROCESSING_STATUS_PROGRESS.put("PRESCRIPTION_PENDING", 10);  // 待确认验光处置单
        PROCESSING_STATUS_PROGRESS.put("PENDING", 20);                // 待加工（门店已备料、待送厂）
        // 2026-12-01 用户口径：门店开单拿好镜架镜片派人送到加工店，工厂看到订单接单再加工。
        // 「已送厂 / 工厂已接单」是真实存在的两段在途，原来没有落点，只能全塞在 PENDING 里。
        PROCESSING_STATUS_PROGRESS.put("SENT", 30);                    // 已送厂（门店已派单送出）
        PROCESSING_STATUS_PROGRESS.put("ACCEPTED", 40);                // 工厂已接单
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
        Set<Long> storeIds = visibleStoreIds(storeRepo);
        Specification<SpectacleOrder> spec = processingSpec(storeIds, processingStatus, status, keyword, startDate, endDate);

        int pageSize = size <= 0 ? 20 : Math.min(size, 500);
        int curPage = page < 1 ? 1 : page;
        // 原实现按 createdAt 倒序（null 排最后）后切片；同秒订单顺序取主键升序，保证翻页稳定
        Page<SpectacleOrder> pg = orderRepo.findAll(spec, PageRequest.of(curPage - 1, pageSize,
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id"))));
        List<SpectacleOrder> pageList = pg.getContent();
        long total = pg.getTotalElements();
        int totalPages = pg.getTotalPages();

        // 计算统计数据
        ProcessingStats stats = processingStats(em, spec);
        long pendingCount = stats.statusCounts.getOrDefault("PENDING", 0L);
        long processingCount = stats.statusCounts.getOrDefault("PROCESSING", 0L);
        long qcCount = stats.statusCounts.getOrDefault("QC", 0L);
        long readyCount = stats.statusCounts.getOrDefault("READY", 0L);

        long totalProcessingMinutes = stats.totalMinutes;
        long avgProcessingMinutes = stats.completedCount == 0 ? 0 : totalProcessingMinutes / stats.completedCount;
        long avgProcessingHours = avgProcessingMinutes / 60;
        long avgProcessingRemainMinutes = avgProcessingMinutes % 60;

        List<Map.Entry<String, Long>> processorRanking = stats.ranking;
        Map<String, Long> processorMinutesMap = stats.minutesMap;

        model.addAttribute("orders", pageList);
        model.addAttribute("total", total);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("processingCount", processingCount);
        model.addAttribute("qcCount", qcCount);
        model.addAttribute("readyCount", readyCount);
        model.addAttribute("completedProcessingCount", stats.completedCount);
        model.addAttribute("totalProcessingMinutes", totalProcessingMinutes);
        model.addAttribute("avgProcessingHours", avgProcessingHours);
        model.addAttribute("avgProcessingRemainMinutes", avgProcessingRemainMinutes);
        model.addAttribute("processorRanking", processorRanking);
        model.addAttribute("processorMinutesMap", processorMinutesMap);
        model.addAttribute("page", curPage);
        model.addAttribute("size", pageSize);
        model.addAttribute("totalPages", Math.max(1, totalPages));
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
        // 与列表页共用同一份筛选条件（原来这里又抄了一遍内存过滤，两处口径容易走偏）
        List<SpectacleOrder> list = orderRepo.findAll(
                processingSpec(visibleStoreIds(storeRepo), processingStatus, status, keyword, startDate, endDate),
                Sort.by(Sort.Order.desc("createdAt"), Sort.Order.asc("id")));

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
