package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.stream.Collectors;

/**
 * ERP AI 智能助手
 *
 * 基于 ERP 现有数据提供智能建议，无需外部 LLM API。
 * 包括: 生产排程建议、质检分析、库存预警、报价参考。
 */
@Service
public class ErpAiAgentService {

    private static final Logger log = LoggerFactory.getLogger(ErpAiAgentService.class);

    /** 不良分类中文映射：与质检页 QC_DEFECT_LABELS 完全一致，不得把英文码吐给 UI。 */
    private static final Map<String, String> DEFECT_LABELS = Map.of(
            "SCRATCH", "划痕", "PRISM", "光度偏差", "PLATING", "电镀瑕疵",
            "ASSEMBLY", "装配缺陷", "OTHER", "其它");
    private static final Map<String, String> PRIORITY_LABELS = Map.of(
            "URGENT", "紧急", "HIGH", "优先", "NORMAL", "正常", "LOW", "较低");

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private final MerchantWorkOrderRepository woRepo;
    private final MerchantMaterialRepository materialRepo;
    private final MerchantQualityInspectionRepository qcRepo;
    private final MerchantSalesOrderRepository salesOrderRepo;
    private final MerchantWorkOrderProcessRepository processRepo;

    public ErpAiAgentService(MerchantWorkOrderRepository woRepo,
                              MerchantMaterialRepository materialRepo,
                              MerchantQualityInspectionRepository qcRepo,
                              MerchantSalesOrderRepository salesOrderRepo,
                              MerchantWorkOrderProcessRepository processRepo) {
        this.woRepo = woRepo;
        this.materialRepo = materialRepo;
        this.qcRepo = qcRepo;
        this.salesOrderRepo = salesOrderRepo;
        this.processRepo = processRepo;
    }

    // ==================== 生产排程建议 ====================

    /**
     * 分析未开始工单，给出排程建议
     */
    public List<Map<String, Object>> suggestSchedule(Long factoryId) {
        List<MerchantWorkOrder> pending = woRepo.findByFactoryIdAndStatusOrderByCreatedAtDesc(factoryId, "PENDING");
        List<Map<String, Object>> suggestions = new ArrayList<>();

        // 按紧急程度排序
        var sorted = pending.stream()
                .sorted(Comparator.<MerchantWorkOrder>comparingInt(
                        w -> "URGENT".equals(w.getPriority()) ? 0 : "HIGH".equals(w.getPriority()) ? 1 : 2)
                        .thenComparing(w -> w.getScheduledDate() != null ? w.getScheduledDate() : LocalDate.MAX))
                .collect(Collectors.toList());

        long lowStock = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId).stream()
                .filter(m -> m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock()).count();
        for (MerchantWorkOrder wo : sorted) {
            Map<String, Object> s = new LinkedHashMap<>();
            s.put("workOrderId", wo.getId());
            s.put("workOrderNo", wo.getWorkOrderNo());
            s.put("productName", wo.getProductName());
            s.put("qty", wo.getTotalQty());
            s.put("priority", PRIORITY_LABELS.getOrDefault(nvl(wo.getPriority()), "正常"));
            if (wo.getScheduledDate() != null) {
                long daysLeft = ChronoUnit.DAYS.between(LocalDate.now(), wo.getScheduledDate());
                s.put("daysLeft", daysLeft);
                s.put("urgency", daysLeft <= 2 ? "紧急" : daysLeft <= 7 ? "优先" : "正常");
            } else {
                s.put("urgency", "待定");
            }
            s.put("suggestion", generateScheduleSuggestion(wo, lowStock));
            suggestions.add(s);
        }
        return suggestions;
    }

    private String generateScheduleSuggestion(MerchantWorkOrder wo, long lowStock) {
        StringBuilder sb = new StringBuilder();
        if ("URGENT".equals(wo.getPriority())) {
            sb.append("【紧急】建议立即排产");
        } else if (wo.getScheduledDate() != null && ChronoUnit.DAYS.between(LocalDate.now(), wo.getScheduledDate()) <= 2) {
            sb.append("建议优先排产，截止日期临近");
        } else {
            sb.append("建议按计划排产");
        }
        if (wo.getCustomerName() != null && !wo.getCustomerName().isBlank()) {
            sb.append("，客户：").append(wo.getCustomerName());
        }
        // 齐套提醒：预警口径与物料库存页一致（minStock>0 && currentStock<=minStock）
        if (lowStock > 0) {
            sb.append("；当前有 ").append(lowStock).append(" 种物料低于预警，排产前请确认齐套");
        }
        return sb.toString();
    }

    // ==================== 质检分析 ====================

    /**
     * 分析不良趋势并给出建议
     */
    public Map<String, Object> analyzeQuality(Long factoryId) {
        List<MerchantQualityInspection> qcs = qcRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        Map<String, Object> analysis = new LinkedHashMap<>();

        // 不良分类统计：按不良件数而非质检单条数汇总，与质检页/数据分析页口径同源
        Map<String, Long> defectQtyByCode = new LinkedHashMap<>();
        for (MerchantQualityInspection q : qcs) {
            if (q.getDefectCategory() == null || q.getDefectiveQty() <= 0) continue;
            defectQtyByCode.merge(q.getDefectCategory(), (long) q.getDefectiveQty(), Long::sum);
        }
        Map<String, Long> defectByCategory = new LinkedHashMap<>();
        defectQtyByCode.forEach((code, qty) ->
                defectByCategory.put(DEFECT_LABELS.getOrDefault(code, code), qty));
        analysis.put("defectByCategory", defectByCategory);

        // 找出不良件数最高的分类
        String topCode = defectQtyByCode.entrySet().stream()
                .max(Map.Entry.comparingByValue())
                .map(Map.Entry::getKey)
                .orElse(null);

        String advice = null;
        // 必须用固定 key 占位：SpEL 的 map.key 访问不存在的 key 会抛 EL1008E，空库也不能缺 key
        String topDefect = topCode == null ? "—" : DEFECT_LABELS.getOrDefault(topCode, topCode);
        analysis.put("topDefect", topDefect);
        if (topCode != null) {
            advice = switch (topCode) {
                case "SCRATCH" -> "建议检查抛光工序和物料搬运流程，划痕不良偏高";
                case "PRISM" -> "建议校准磨边设备，光度偏差不良偏高";
                case "PLATING" -> "建议检查电镀/镀膜工序参数，电镀不良偏高";
                case "ASSEMBLY" -> "建议加强组装工序培训，装配缺陷偏高";
                default -> DEFECT_LABELS.getOrDefault(topCode, topCode) + "不良偏高，建议排查相关工序";
            };
        }
        analysis.put("advice", advice);

        // 不良率趋势
        long totalInspected = qcs.stream().mapToInt(MerchantQualityInspection::getTotalQty).sum();
        long totalDefective = qcs.stream().mapToInt(MerchantQualityInspection::getDefectiveQty).sum();
        analysis.put("totalInspected", totalInspected);
        analysis.put("totalDefective", totalDefective);
        analysis.put("defectRate", totalInspected > 0 ?
                String.format("%.2f%%", totalDefective * 100.0 / totalInspected) : "0%");
        analysis.put("inspectionCount", qcs.size());

        return analysis;
    }

    // ==================== 库存补给建议 ====================

    /**
     * 建议需要补货的物料
     */
    public List<Map<String, Object>> suggestReplenishment(Long factoryId) {
        List<MerchantMaterial> mats = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
        List<Map<String, Object>> suggestions = new ArrayList<>();

        for (MerchantMaterial m : mats) {
            if (m.getCurrentStock() <= m.getMinStock() && m.getMinStock() > 0) {
                Map<String, Object> s = new LinkedHashMap<>();
                s.put("materialName", m.getMaterialName());
                s.put("category", m.getCategory());
                s.put("currentStock", m.getCurrentStock());
                s.put("minStock", m.getMinStock());
                int suggestQty = Math.max(m.getMinStock() * 3 - m.getCurrentStock(), 10);
                s.put("suggestQty", suggestQty);
                s.put("suggestion", "建议补货 " + suggestQty + " " + m.getUnit()
                        + "（当前 " + m.getCurrentStock() + "/" + m.getMinStock() + "）");
                suggestions.add(s);
            }
        }
        return suggestions;
    }

    // ==================== 报价参考 ====================

    /**
     * 基于历史数据给出报价参考
     */
    public Map<String, Object> suggestPrice(Long factoryId, String productName) {
        Map<String, Object> result = new LinkedHashMap<>();
        if (productName == null || productName.isBlank()) {
            result.put("hasHistory", false);
            result.put("suggestion", "请先输入产品名称，再查询历史报价");
            return result;
        }
        List<MerchantSalesOrder> completed = salesOrderRepo.findByFactoryIdAndStatusOrderByCreatedAtDesc(factoryId, "COMPLETED");
        // 找同类产品
        var similar = completed.stream()
                .filter(o -> o.getProductName() != null && productName != null
                        && (o.getProductName().contains(productName) || productName.contains(o.getProductName())))
                .collect(Collectors.toList());

        if (similar.isEmpty()) {
            result.put("hasHistory", false);
            result.put("suggestion", "无同类产品历史报价，建议参考成本价加合理利润定价");
        } else {
            double avgPrice = similar.stream()
                    .filter(o -> o.getQuotedPrice() != null)
                    .mapToDouble(o -> o.getQuotedPrice().doubleValue())
                    .average().orElse(0);
            double maxPrice = similar.stream()
                    .filter(o -> o.getQuotedPrice() != null)
                    .mapToDouble(o -> o.getQuotedPrice().doubleValue())
                    .max().orElse(0);
            double minPrice = similar.stream()
                    .filter(o -> o.getQuotedPrice() != null)
                    .mapToDouble(o -> o.getQuotedPrice().doubleValue())
                    .min().orElse(0);
            result.put("hasHistory", true);
            result.put("avgPrice", avgPrice);
            result.put("maxPrice", maxPrice);
            result.put("minPrice", minPrice);
            result.put("historyCount", similar.size());
            result.put("suggestion", String.format("历史报价区间 ¥%.2f ~ ¥%.2f，均价 ¥%.2f（共%d单）",
                    minPrice, maxPrice, avgPrice, similar.size()));
        }
        return result;
    }

    // ==================== 生产进度总览 ====================

    /**
     * 生产状态智能摘要
     */
    public String generateProductionSummary(Long factoryId) {
        List<MerchantWorkOrder> all = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        long pending = all.stream().filter(w -> "PENDING".equals(w.getStatus())).count();
        long inProcess = all.stream().filter(w -> "IN_PROCESS".equals(w.getStatus())).count();
        long completed = all.stream().filter(w -> "COMPLETED".equals(w.getStatus())).count();
        int defective = all.stream().mapToInt(MerchantWorkOrder::getDefectiveQty).sum();

        StringBuilder sb = new StringBuilder();
        if (all.isEmpty()) {
            sb.append("暂无工单数据，先建工单并报工、录质检与物料后即可生成生产摘要。");
        } else {
            sb.append("当前共 ").append(all.size()).append(" 个工单。");
            if (pending > 0) sb.append("待排产 ").append(pending).append(" 个。");
            if (inProcess > 0) sb.append("生产中 ").append(inProcess).append(" 个。");
            if (completed > 0) sb.append("已完成 ").append(completed).append(" 个。");
            if (defective > 0) sb.append("不良品累计 ").append(defective).append(" 件，需关注。");
        }

        // 低库存：预警口径与物料库存页 / suggestReplenishment 完全一致
        List<MerchantMaterial> lowStock = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId).stream()
                .filter(m -> m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock())
                .collect(Collectors.toList());
        if (!lowStock.isEmpty()) {
            sb.append("低库存物料 ").append(lowStock.size()).append(" 种：");
            sb.append(lowStock.stream().map(MerchantMaterial::getMaterialName).collect(Collectors.joining("、")));
            sb.append("。");
        } else if (all.isEmpty()) {
            sb.append("物料库存暂无预警。");
        }

        return sb.toString();
    }

    // ==================== 智能库存助手（对话式） ====================

    /**
     * 解析用户输入并返回当前对话状态。
     * 支持: 入库、出库、盘点
     * 逐步引导用户补全信息，最终提交审核。
     *
     * @param factoryId 商家ID
     * @param message   用户输入
     * @param session   当前对话上下文（调用方维护的Map）
     * @return 回复消息 + 是否就绪
     */
    public Map<String, Object> processInventoryChat(Long factoryId, String message, Map<String, Object> session) {
        Map<String, Object> result = new LinkedHashMap<>();
        String msg = message.trim();

        // 初始化会话
        if (!session.containsKey("step")) {
            session.put("step", 0);
            session.put("operation", null);
            session.put("materialId", null);
            session.put("materialName", null);
            session.put("qty", 0);
            session.put("remark", "");
        }

        int step = (int) session.get("step");

        // 全局重置必须放在任何 step 分支之前，否则确认卡片状态下点「重新开始」会被 step 3 拦截
        if ("重新开始".equals(msg)) {
            session.clear();
            result.put("reply", "您好！请告诉我您想做什么？例如：\n- 入库50副钛合金镜框\n- 出库20副半框镜架\n- 盘点物料");
            result.put("ready", false);
            return result;
        }

        // --- Step 0: 识别操作类型；一句话已含物料与数量时直达确认，避免快捷问题还要重输 ---
        if (step == 0) {
            String op = null;
            if (msg.contains("入库") || msg.contains("进") || msg.contains("INBOUND")) op = "INBOUND";
            else if (msg.contains("出库") || msg.contains("出") || msg.contains("OUTBOUND")) op = "OUTBOUND";
            else if (msg.contains("盘点") || msg.contains("STOCKTAKE")) op = "STOCKTAKE";
            if (op == null) {
                result.put("reply", "您好！请告诉我您想做什么？例如：\n- 入库50副钛合金镜框\n- 出库20副半框镜架\n- 盘点物料");
                result.put("ready", false);
                return result;
            }
            session.put("operation", op);
            if ("STOCKTAKE".equals(op) && (msg.contains("全部") || msg.replaceAll("盘点|STOCKTAKE", "").trim().isEmpty())) {
                session.put("materialId", -1L);
                session.put("materialName", "全部物料");
                session.put("qty", 0);
                session.put("step", 3);
                result.put("reply", prepareSummary(session, factoryId));
                result.put("ready", true);
                return result;
            }
            String clean = msg.replaceAll("入库|出库|盘点|进|出|INBOUND|OUTBOUND|STOCKTAKE", "")
                    .replaceAll("[副片个盒卷件 \\t，,。.:：\\-]", "");
            int qty = 0;
            java.util.regex.Matcher m = java.util.regex.Pattern.compile("(\\d+)").matcher(clean);
            if (m.find()) {
                try { qty = Integer.parseInt(m.group(1)); }
                catch (NumberFormatException ignored) { qty = 0; }
                clean = clean.replace(m.group(1), "");
            }
            final String kw = clean;
            List<MerchantMaterial> matches = kw.isEmpty() ? List.of()
                    : materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId).stream()
                    .filter(x -> (x.getMaterialName() != null && x.getMaterialName().contains(kw))
                            || (x.getMaterialCode() != null && x.getMaterialCode().equalsIgnoreCase(kw)))
                    .collect(Collectors.toList());
            if (matches.size() == 1 && qty > 0 && !"STOCKTAKE".equals(op)) {
                MerchantMaterial x = matches.get(0);
                session.put("materialId", x.getId());
                session.put("materialName", x.getMaterialName());
                session.put("qty", qty);
                session.put("step", 3);
                result.put("reply", prepareSummary(session, factoryId));
                result.put("ready", true);
                return result;
            }
            session.put("step", 1);
            if (matches.size() > 1) {
                result.put("reply", "找到多个匹配物料：" + matches.stream().map(MerchantMaterial::getMaterialName)
                        .collect(Collectors.joining("、")) + "\n请精确输入物料名称：");
            } else {
                result.put("reply", "好的，" + ("INBOUND".equals(op) ? "入库" : "出库") +
                        "操作。请告诉我物料名称或编码（如：钛合金镜框、MAT001）：");
            }
            result.put("ready", false);
            return result;
        }

        // --- Step 1: 识别物料 ---
        if (step == 1) {
            String keyword = msg.replaceAll("\\d+", "").trim();
            // 空关键词不能走 contains("")，否则纯数字输入会匹配到全部物料
            List<MerchantMaterial> matches = keyword.isEmpty() ? List.of()
                    : materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId).stream()
                    .filter(m -> (m.getMaterialName() != null && m.getMaterialName().contains(keyword))
                            || (m.getMaterialCode() != null && m.getMaterialCode().equals(msg.trim())))
                    .collect(Collectors.toList());

            if ("全部".equals(msg.trim()) && "STOCKTAKE".equals(session.get("operation"))) {
                session.put("materialId", -1L);
                session.put("materialName", "全部物料");
                session.put("step", 3);
                result.put("reply", prepareSummary(session, factoryId));
                result.put("ready", true);
                return result;
            }

            if (matches.isEmpty()) {
                // 尝试从输入中提取数字作为数量，剩余部分作为物料名
                String qtyStr = msg.replaceAll("[^0-9]", "");
                String namePart = msg.replaceAll("[0-9]", "").replace("入库", "").replace("出库", "").replace("盘点", "").trim();
                if (!qtyStr.isEmpty()) {
                    try { session.put("qty", Integer.parseInt(qtyStr)); }
                    catch (NumberFormatException ignored) { session.put("qty", 0); }
                }
                if (!namePart.isEmpty()) {
                    matches = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId).stream()
                            .filter(m -> m.getMaterialName() != null && m.getMaterialName().contains(namePart))
                            .collect(Collectors.toList());
                }
                if (matches.isEmpty()) {
                    result.put("reply", "未找到物料「" + (namePart.isEmpty() ? msg : namePart) + "」，请重新输入物料名称或编码：");
                    result.put("ready", false);
                    return result;
                }
            }

            if (matches.size() == 1) {
                MerchantMaterial m = matches.get(0);
                session.put("materialId", m.getId());
                session.put("materialName", m.getMaterialName());
                session.put("step", 2);
                result.put("reply", "已选择物料: " + m.getMaterialName() + "（当前库存: " + m.getCurrentStock() + "）\n请输入数量：");
            } else {
                String names = matches.stream().map(MerchantMaterial::getMaterialName).collect(Collectors.joining("、"));
                result.put("reply", "找到多个匹配物料：" + names + "\n请精确输入物料名称：");
            }
            result.put("ready", false);
            return result;
        }

        // --- Step 2: 输入数量 ---
        if (step == 2) {
            String qtyStr = msg.replaceAll("[^0-9]", "");
            if (qtyStr.isEmpty()) {
                result.put("reply", "请输入有效数字数量：");
                result.put("ready", false);
                return result;
            }
            try {
                session.put("qty", Integer.parseInt(qtyStr));
            } catch (NumberFormatException e) {
                result.put("reply", "数量超出范围，请输入不超过 2147483647 的整数：");
                result.put("ready", false);
                return result;
            }
            session.put("step", 3);
            result.put("reply", prepareSummary(session, factoryId));
            result.put("ready", true);
            return result;
        }

        // --- Step 3: 等待确认或修改 ---
        if (step == 3) {
            if ("修改".equals(msg)) {
                session.put("step", 1);
                session.put("materialId", null);
                session.put("materialName", null);
                session.put("qty", 0);
                result.put("reply", "请重新输入物料名称或编码：");
            } else {
                result.put("reply", "请回复「确认」执行本次操作，或回复「修改」重新填写；如需切换操作类型请回复「重新开始」");
            }
            result.put("ready", false);
            return result;
        }
        result.put("reply", "请重新选择操作：入库、出库或盘点");
        result.put("ready", false);
        return result;
    }

    private String prepareSummary(Map<String, Object> session, Long factoryId) {
        String op = (String) session.get("operation");
        String matName = (String) session.get("materialName");
        int qty = (int) session.get("qty");
        Long matId = (Long) session.get("materialId");

        String opLabel = switch (op) {
            case "INBOUND" -> "入库";
            case "OUTBOUND" -> "出库";
            case "STOCKTAKE" -> "盘点";
            default -> op;
        };

        StringBuilder sb = new StringBuilder();
        sb.append("请确认以下操作：\n\n");
        sb.append("📋 操作类型: ").append(opLabel).append("\n");

        if (matId != null && matId == -1L) {
            sb.append("📦 物料: 全部物料\n");
        } else {
            sb.append("📦 物料: ").append(matName).append("\n");
        }
        if (!"STOCKTAKE".equals(op)) {
            sb.append("🔢 数量: ").append(qty).append("\n");
        }

        // 操作后库存预测
        if (matId != null && matId > 0) {
            MerchantMaterial m = materialRepo.findById(matId).orElse(null);
            if (m != null) {
                int afterStock = switch (op) {
                    case "INBOUND" -> m.getCurrentStock() + qty;
                    case "OUTBOUND" -> Math.max(0, m.getCurrentStock() - qty);
                    default -> m.getCurrentStock();
                };
                sb.append("📊 当前库存: ").append(m.getCurrentStock()).append(" → 操作后: ").append(afterStock).append("\n");
                if (afterStock <= m.getMinStock()) {
                    sb.append("⚠️ 注意: 操作后库存低于预警值(").append(m.getMinStock()).append(")\n");
                }
            }
        }

        sb.append("\n确认无误请回复「确认」，如需修改请回复「修改」");
        return sb.toString();
    }
}
