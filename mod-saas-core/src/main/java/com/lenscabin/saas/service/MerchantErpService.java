package com.lenscabin.saas.service;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.concurrent.atomic.AtomicLong;
import java.util.stream.Collectors;

/**
 * 商家ERP+MES 服务
 *
 * 物料库存、工单管理、BOM、质检、计件工资、简易财务
 */
@Service
public class MerchantErpService {

    private static final Logger log = LoggerFactory.getLogger(MerchantErpService.class);
    private static final AtomicLong seq = new AtomicLong(1001);

    private final MerchantMaterialRepository materialRepo;
    private final MerchantMaterialTxRepository txRepo;
    private final MerchantWorkOrderRepository woRepo;
    private final MerchantWorkOrderProcessRepository processRepo;
    private final MerchantBomItemRepository bomRepo;
    private final MerchantQualityInspectionRepository qcRepo;
    private final MerchantPieceRateWageRepository wageRepo;
    private final MerchantSalesOrderRepository salesOrderRepo;
    private final MerchantCustomerRepository customerRepo;
    private final MerchantInventoryOpRepository invOpRepo;

    public MerchantErpService(MerchantMaterialRepository materialRepo,
                              MerchantMaterialTxRepository txRepo,
                              MerchantWorkOrderRepository woRepo,
                              MerchantWorkOrderProcessRepository processRepo,
                              MerchantBomItemRepository bomRepo,
                              MerchantQualityInspectionRepository qcRepo,
                              MerchantPieceRateWageRepository wageRepo,
                              MerchantSalesOrderRepository salesOrderRepo,
                              MerchantCustomerRepository customerRepo,
                              MerchantInventoryOpRepository invOpRepo) {
        this.materialRepo = materialRepo;
        this.txRepo = txRepo;
        this.woRepo = woRepo;
        this.processRepo = processRepo;
        this.bomRepo = bomRepo;
        this.qcRepo = qcRepo;
        this.wageRepo = wageRepo;
        this.salesOrderRepo = salesOrderRepo;
        this.customerRepo = customerRepo;
        this.invOpRepo = invOpRepo;
    }

    // ==================== 物料库存 ====================

    public List<MerchantMaterial> getMaterials(Long factoryId, String category) {
        if (category != null && !category.isBlank()) {
            return materialRepo.findByFactoryIdAndCategoryOrderByMaterialNameAsc(factoryId, category);
        }
        return materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
    }

    @Transactional
    public MerchantMaterial createMaterial(MerchantMaterial m) {
        if (m.getMaterialCode() == null || m.getMaterialCode().isBlank()) {
            m.setMaterialCode("MAT" + System.currentTimeMillis() % 1000000);
        }
        return materialRepo.save(m);
    }

    @Transactional
    public MerchantMaterialTransaction recordTransaction(Long factoryId, Long materialId, String type,
                                                          int qty, String refNo, String operator, String remark) {
        MerchantMaterial mat = materialRepo.findById(materialId).orElse(null);
        if (mat == null) return null;
        int before = mat.getCurrentStock();
        int after = type.equals("INBOUND") || type.equals("STOCKTAKE_PLUS")
                ? before + Math.abs(qty) : before - Math.abs(qty);
        mat.setCurrentStock(Math.max(0, after));
        materialRepo.save(mat);

        MerchantMaterialTransaction tx = new MerchantMaterialTransaction();
        tx.setFactoryId(factoryId); tx.setMaterialId(materialId);
        tx.setMaterialName(mat.getMaterialName()); tx.setType(type);
        tx.setQuantity(type.equals("INBOUND") ? Math.abs(qty) : -Math.abs(qty));
        tx.setBeforeQuantity(before); tx.setAfterQuantity(mat.getCurrentStock());
        tx.setReferenceNo(refNo); tx.setBatchNo(mat.getBatchNo());
        tx.setOperator(operator); tx.setRemark(remark);
        return txRepo.save(tx);
    }

    public List<MerchantMaterialTransaction> getTransactions(Long factoryId, Long materialId) {
        if (materialId != null) return txRepo.findByMaterialIdOrderByCreatedAtDesc(materialId);
        return txRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
    }

    public List<MerchantMaterial> getLowStockAlerts(Long factoryId) {
        return materialRepo.findByFactoryIdAndCurrentStockLessThanEqualAndMinStockGreaterThan(factoryId, 0, 0);
    }

    // ==================== BOM ====================

    public List<MerchantBomItem> getBoms(Long factoryId) {
        return bomRepo.findByFactoryId(factoryId);
    }

    @Transactional
    public MerchantBomItem saveBom(MerchantBomItem bom) {
        return bomRepo.save(bom);
    }

    @Transactional
    public void deleteBom(Long id) {
        bomRepo.deleteById(id);
    }

    // ==================== 工单管理 ====================

    public List<MerchantWorkOrder> getWorkOrders(Long factoryId, String status) {
        if (status != null && !status.isBlank()) {
            return woRepo.findByFactoryIdAndStatusOrderByCreatedAtDesc(factoryId, status);
        }
        return woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
    }

    @Transactional
    public MerchantWorkOrder createWorkOrder(MerchantWorkOrder wo) {
        return createWorkOrder(wo, null);
    }

    /**
     * 创建工单；若给定 BOM 工序流程，则按该流程生成工序，否则使用默认 6 道眼镜工序。
     */
    @Transactional
    public MerchantWorkOrder createWorkOrder(MerchantWorkOrder wo, List<String> processCodes) {
        wo.setWorkOrderNo("WO" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + String.format("%05d", seq.incrementAndGet() % 100000));
        wo = woRepo.save(wo);
        // 根据BOM自动生成工序
        if (processCodes != null && !processCodes.isEmpty()) {
            initProcesses(wo, processCodes);
        } else {
            initProcesses(wo);
        }
        return wo;
    }

    /** 工序代码 → 中文名；未知代码原样作为工序名保留。 */
    private static final Map<String, String> PROCESS_NAMES = Map.of(
            "STAMPING", "冲压", "POLISHING", "抛光", "PLATING", "电镀",
            "PAINTING", "喷漆", "ASSEMBLY", "组装", "EDGING", "磨边");

    private void initProcesses(MerchantWorkOrder wo, List<String> processCodes) {
        int seq = 1;
        for (String code : processCodes) {
            if (code == null || code.isBlank()) continue;
            MerchantWorkOrderProcess proc = new MerchantWorkOrderProcess();
            proc.setWorkOrderId(wo.getId());
            proc.setProcessSeq(seq++);
            proc.setProcessType(code);
            proc.setProcessName(PROCESS_NAMES.getOrDefault(code, code));
            proc.setStatus("PENDING");
            proc.setUnitPrice(BigDecimal.ZERO);
            processRepo.save(proc);
        }
    }

    private void initProcesses(MerchantWorkOrder wo) {
        // 默认眼镜生产工序
        String[][] defaultProcesses = {
            {"STAMPING", "冲压"}, {"POLISHING", "抛光"},
            {"PLATING", "电镀"}, {"PAINTING", "喷漆"},
            {"ASSEMBLY", "组装"}, {"EDGING", "磨边"}
        };
        int seq = 1;
        for (String[] p : defaultProcesses) {
            MerchantWorkOrderProcess proc = new MerchantWorkOrderProcess();
            proc.setWorkOrderId(wo.getId());
            proc.setProcessSeq(seq++);
            proc.setProcessType(p[0]);
            proc.setProcessName(p[1]);
            proc.setStatus("PENDING");
            proc.setUnitPrice(BigDecimal.ZERO);
            processRepo.save(proc);
        }
    }

    public List<MerchantWorkOrderProcess> getProcesses(Long workOrderId) {
        return processRepo.findByWorkOrderIdOrderByProcessSeqAsc(workOrderId);
    }

    @Transactional
    public MerchantWorkOrderProcess reportProcess(Long processId, int qty, String worker) {
        return reportProcess(processId, qty, worker, null);
    }

    /**
     * 工序报工。unitPrice 非空时一并写入工序计件单价 —— 单价此前无任何设置入口，
     * 导致计件工资永远算成 0 元。
     */
    @Transactional
    public MerchantWorkOrderProcess reportProcess(Long processId, int qty, String worker, BigDecimal unitPrice) {
        MerchantWorkOrderProcess p = processRepo.findById(processId).orElse(null);
        if (p == null) return null;
        p.setReportedQty(p.getReportedQty() + qty);
        p.setApprovedQty(p.getApprovedQty() + qty);
        p.setAssignedWorker(worker);
        if (unitPrice != null && unitPrice.compareTo(BigDecimal.ZERO) >= 0) {
            p.setUnitPrice(unitPrice.setScale(2, java.math.RoundingMode.HALF_UP));
        }
        p.setStatus("COMPLETED");
        p.setCompletedAt(LocalDateTime.now());
        processRepo.save(p);
        // 更新工单进度
        MerchantWorkOrder wo = woRepo.findById(p.getWorkOrderId()).orElse(null);
        if (wo != null) {
            wo.setCompletedQty(wo.getCompletedQty() + qty);
            wo.setCurrentProcessSeq(p.getProcessSeq());
            boolean allDone = processRepo.findByWorkOrderIdAndStatus(p.getWorkOrderId(), "PENDING").isEmpty();
            if (allDone) { wo.setStatus("COMPLETED"); wo.setCompletedDate(LocalDate.now()); }
            else { wo.setStatus("IN_PROCESS"); }
            woRepo.save(wo);
        }
        return p;
    }

    // ==================== 质检 ====================

    @Transactional
    public MerchantQualityInspection createInspection(MerchantQualityInspection qc) {
        qc.setInspectionNo("QC" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + String.format("%04d", seq.incrementAndGet() % 10000));
        if (qc.getTotalQty() > 0) {
            qc.setDefectiveRate(BigDecimal.valueOf(qc.getDefectiveQty())
                    .multiply(BigDecimal.valueOf(100))
                    .divide(BigDecimal.valueOf(qc.getTotalQty()), 2, java.math.RoundingMode.HALF_UP));
        }
        qc.setInspectionDate(LocalDateTime.now());
        qc = qcRepo.save(qc);

        // 如果不良数>0，自动增加工单不良数
        if (qc.getDefectiveQty() > 0) {
            MerchantWorkOrder wo = woRepo.findById(qc.getWorkOrderId()).orElse(null);
            if (wo != null) {
                wo.setDefectiveQty(wo.getDefectiveQty() + qc.getDefectiveQty());
                woRepo.save(wo);
            }
        }
        return qc;
    }

    public List<MerchantQualityInspection> getInspections(Long factoryId, Long workOrderId) {
        if (workOrderId != null) return qcRepo.findByWorkOrderIdOrderByCreatedAtDesc(workOrderId);
        return qcRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
    }

    // ==================== 计件工资 ====================

    /**
     * 计算某月计件工资。
     *
     * <p>按 (工人, 工序) 维度做 upsert：同一组合已存在则原地更新数量与金额，不存在才新建。
     * 旧实现是「把该月旧记录全部置 DRAFT，再逐条 NEW 并 save」，旧记录从不删除 ——
     * 重复点一次「自动计算」工资总额就翻一倍。</p>
     *
     * <p>month 支持 yyyyMM 与 yyyy-MM 两种写法，空则取当前月。</p>
     */
    @Transactional
    public List<MerchantPieceRateWage> calculateMonthlyWages(Long factoryId, String month) {
        String m = normalizeMonth(month);
        if (m == null) return List.of();

        // 从当月已完成的工序汇总
        List<MerchantWorkOrderProcess> completed = processRepo.findAll().stream()
                .filter(p -> "COMPLETED".equals(p.getStatus()))
                .filter(p -> {
                    MerchantWorkOrder wo = woRepo.findById(p.getWorkOrderId()).orElse(null);
                    return wo != null && wo.getFactoryId().equals(factoryId);
                })
                .filter(p -> p.getCompletedAt() != null
                        && m.equals(p.getCompletedAt().format(DateTimeFormatter.ofPattern("yyyyMM"))))
                .collect(Collectors.toList());

        // (工人||工序) → 该组合的合格数、加权单价与记录条数
        Map<String, long[]> qtyAgg = new LinkedHashMap<>();
        Map<String, BigDecimal> priceAgg = new LinkedHashMap<>();
        Map<String, Integer> cntAgg = new LinkedHashMap<>();
        Map<String, String> typeAgg = new LinkedHashMap<>();
        Map<String, String> nameAgg = new LinkedHashMap<>();
        for (MerchantWorkOrderProcess p : completed) {
            if (p.getAssignedWorker() == null || p.getAssignedWorker().isBlank()) continue;
            if (p.getUnitPrice() == null) continue;   // 没设单价的不计
            String key = p.getAssignedWorker() + "||" + nvl(p.getProcessType());
            qtyAgg.computeIfAbsent(key, k -> new long[1])[0] += p.getApprovedQty();
            priceAgg.merge(key, p.getUnitPrice(), BigDecimal::add);
            cntAgg.merge(key, 1, Integer::sum);
            typeAgg.putIfAbsent(key, nvl(p.getProcessType()));
            nameAgg.putIfAbsent(key, nvl(p.getProcessName()));
        }

        // 已有记录按 (工人||工序) 建索引，用于原地更新（重复计算不再翻倍）
        Map<String, MerchantPieceRateWage> existing = new LinkedHashMap<>();
        for (MerchantPieceRateWage w : wageRepo.findByFactoryIdAndMonthOrderByWorkerNameAsc(factoryId, m)) {
            existing.put(w.getWorkerName() + "||" + nvl(w.getProcessType()), w);
        }

        List<MerchantPieceRateWage> results = new ArrayList<>();
        for (Map.Entry<String, long[]> entry : qtyAgg.entrySet()) {
            String key = entry.getKey();
            long qty = entry.getValue()[0];
            BigDecimal priceSum = priceAgg.getOrDefault(key, BigDecimal.ZERO);
            // 同一组合可能有多道工序记录，单价取平均
            BigDecimal avgPrice = priceSum.divide(
                    BigDecimal.valueOf(Math.max(1, cntAgg.getOrDefault(key, 1))),
                    2, java.math.RoundingMode.HALF_UP);
            MerchantPieceRateWage wage = existing.get(key);
            if (wage == null) {
                wage = new MerchantPieceRateWage();
                wage.setFactoryId(factoryId);
                wage.setWorkerName(key.split("\\|\\|")[0]);
                wage.setMonth(m);
                wage.setProcessType(typeAgg.get(key));
                wage.setProcessName(nameAgg.get(key));
                wage.setStatus("DRAFT");
            }
            wage.setTotalQty((int) qty);
            wage.setUnitPrice(avgPrice);
            wage.setTotalWage(avgPrice.multiply(BigDecimal.valueOf(qty)));
            // 已确认 / 已发放的不被自动计算覆盖，避免把已发工资打回草稿
            if (!"CONFIRMED".equals(wage.getStatus()) && !"PAID".equals(wage.getStatus())) {
                wage.setStatus("DRAFT");
            }
            results.add(wageRepo.save(wage));
        }
        return results;
    }

    /** 空值安全取值。 */
    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String nvl(String s, String def) {
        return s == null || s.isBlank() ? def : s;
    }

    /** 月份归一：yyyyMM / yyyy-MM → yyyyMM；空 → 当前月；无法识别 → null。 */
    public static String normalizeMonth(String month) {
        if (month == null || month.isBlank()) {
            return LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMM"));
        }
        String s = month.trim().replace("-", "").replace("/", "");
        if (s.length() == 6 && s.chars().allMatch(Character::isDigit)) return s;
        return null;
    }


    public List<MerchantPieceRateWage> getWages(Long factoryId, String month) {
        if (month != null && !month.isBlank()) {
            return wageRepo.findByFactoryIdAndMonthOrderByWorkerNameAsc(factoryId, month);
        }
        return wageRepo.findByFactoryIdOrderByMonthDesc(factoryId);
    }

    @Transactional
    public MerchantPieceRateWage saveWage(MerchantPieceRateWage w) {
        return wageRepo.save(w);
    }

    // ==================== 看板数据 ====================

    public Map<String, Object> getWorkshopKanban(Long factoryId) {
        Map<String, Object> data = new LinkedHashMap<>();
        List<MerchantWorkOrder> all = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        data.put("totalOrders", all.size());
        data.put("inProcess", all.stream().filter(o -> "IN_PROCESS".equals(o.getStatus())).count());
        data.put("completed", all.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count());
        data.put("pending", all.stream().filter(o -> "PENDING".equals(o.getStatus())).count());
        data.put("totalDefective", all.stream().mapToInt(MerchantWorkOrder::getDefectiveQty).sum());

        List<MerchantMaterial> lowStock = getLowStockAlerts(factoryId);
        data.put("lowStockCount", lowStock.size());
        data.put("lowStockItems", lowStock.stream().map(MerchantMaterial::getMaterialName).toList());
        return data;
    }

    // ==================== 简易财务 ====================

    public Map<String, Object> getFinanceSummary(Long factoryId) {
        Map<String, Object> r = new LinkedHashMap<>();
        List<MerchantMaterial> mats = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
        BigDecimal totalInventoryValue = BigDecimal.ZERO;
        for (MerchantMaterial m : mats) {
            if (m.getPurchasePrice() != null) {
                totalInventoryValue = totalInventoryValue.add(
                        m.getPurchasePrice().multiply(BigDecimal.valueOf(m.getCurrentStock())));
            }
        }
        r.put("totalInventoryValue", totalInventoryValue);
        r.put("totalMaterials", mats.size());

        List<MerchantWorkOrder> orders = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        r.put("totalOrders", orders.size());
        r.put("completedOrders", orders.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count());

        List<MerchantPieceRateWage> wages = wageRepo.findByFactoryIdOrderByMonthDesc(factoryId);
        BigDecimal totalWages = wages.stream()
                .filter(w -> w.getTotalWage() != null)
                .map(MerchantPieceRateWage::getTotalWage)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        r.put("totalWages", totalWages);

        // ─── 应收/应付统计 ───
        List<MerchantSalesOrder> sos = salesOrderRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        BigDecimal totalReceivable = BigDecimal.ZERO;
        int receivableCount = 0;
        for (MerchantSalesOrder so : sos) {
            if ("COMPLETED".equals(so.getStatus()) || "SHIPPED".equals(so.getStatus())) {
                BigDecimal amt = so.getTotalAmount() != null ? so.getTotalAmount() : BigDecimal.ZERO;
                totalReceivable = totalReceivable.add(amt);
                receivableCount++;
            }
        }
        r.put("totalReceivable", totalReceivable);
        r.put("receivableCount", receivableCount);
        r.put("totalSalesOrders", sos.size());

        // 应付（物料采购 - 简化，取有采购价的物料）
        BigDecimal totalPayable = BigDecimal.ZERO;
        for (MerchantMaterial m : mats) {
            if (m.getPurchasePrice() != null && m.getCurrentStock() > 0) {
                totalPayable = totalPayable.add(m.getPurchasePrice().multiply(BigDecimal.valueOf(m.getCurrentStock())));
            }
        }
        r.put("totalPayable", totalPayable);

        // 客户对账单
        List<Map<String, Object>> reconciliation = new ArrayList<>();
        Map<Long, List<MerchantSalesOrder>> byCustomer = sos.stream()
                .filter(o -> o.getCustomerName() != null && !o.getCustomerName().isBlank()
                        && ("COMPLETED".equals(o.getStatus()) || "SHIPPED".equals(o.getStatus())))
                .collect(Collectors.groupingBy(o -> (long) o.getCustomerName().hashCode()));
        for (var entry : byCustomer.entrySet()) {
            Map<String, Object> item = new LinkedHashMap<>();
            String name = entry.getValue().get(0).getCustomerName();
            item.put("customerName", name);
            BigDecimal total = entry.getValue().stream()
                    .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            item.put("totalAmount", total);
            item.put("orderCount", entry.getValue().size());
            reconciliation.add(item);
        }
        r.put("reconciliation", reconciliation);

        return r;
    }

    // ==================== 销售订单管理 ====================

    public List<MerchantSalesOrder> getSalesOrders(Long factoryId, String status) {
        if (status != null && !status.isBlank()) {
            return salesOrderRepo.findByFactoryIdAndStatusOrderByCreatedAtDesc(factoryId, status);
        }
        return salesOrderRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
    }

    @Transactional
    public MerchantSalesOrder createSalesOrder(MerchantSalesOrder so) {
        so.setOrderNo("SO" + LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                + String.format("%05d", seq.incrementAndGet() % 100000));
        so.setStatus("QUOTING");
        return salesOrderRepo.save(so);
    }

    @Transactional
    public MerchantSalesOrder reviewOrder(Long orderId, boolean approved, String reviewer, String comment) {
        MerchantSalesOrder so = salesOrderRepo.findById(orderId).orElse(null);
        if (so == null) return null;
        so.setStatus(approved ? "APPROVED" : "CANCELLED");
        so.setReviewer(reviewer);
        so.setReviewComment(comment);
        so.setReviewedAt(LocalDateTime.now());
        salesOrderRepo.save(so);

        if (approved) {
            // 自动生成生产工单
            MerchantWorkOrder wo = new MerchantWorkOrder();
            wo.setFactoryId(so.getFactoryId());
            wo.setProductName(so.getProductName());
            wo.setTotalQty(so.getQuantity());
            wo.setSourceType(so.getOrderType());
            wo.setSourceNo(so.getOrderNo());
            wo.setCustomerName(so.getCustomerName());
            wo.setSettlementPeriod(so.getSettlementPeriod());
            wo.setStatus("PENDING");
            wo = createWorkOrder(wo);
            so.setWorkOrderNo(wo.getWorkOrderNo());
            so.setStatus("IN_PRODUCTION");
            salesOrderRepo.save(so);
        }
        return so;
    }

    @Transactional
    public MerchantSalesOrder shipOrder(Long orderId, int qty) {
        MerchantSalesOrder so = salesOrderRepo.findById(orderId).orElse(null);
        if (so == null) return null;
        so.setShippedQty(so.getShippedQty() + qty);
        if (so.getShippedQty() >= so.getQuantity()) {
            so.setStatus("COMPLETED");
            so.setCompletedAt(LocalDateTime.now());
        } else {
            so.setStatus("SHIPPED");
        }
        so.setShippedAt(LocalDateTime.now());
        return salesOrderRepo.save(so);
    }

    // ==================== 批次追溯 ====================

    /**
     * 按物料批次号追溯完整链路
     * 原料批次 → 物料流水 → 工单 → 质检 → 成品入库
     */
    public Map<String, Object> traceByBatch(String batchNo) {
        Map<String, Object> result = new LinkedHashMap<>();
        result.put("batchNo", batchNo);

        // 物料信息
        List<MerchantMaterial> mats = materialRepo.findAll().stream()
                .filter(m -> batchNo.equals(m.getBatchNo()))
                .collect(Collectors.toList());
        result.put("materials", mats);

        // 物料流水
        List<MerchantMaterialTransaction> txs = txRepo.findAll().stream()
                .filter(t -> batchNo.equals(t.getBatchNo()))
                .sorted(Comparator.comparing(MerchantMaterialTransaction::getCreatedAt))
                .collect(Collectors.toList());
        result.put("transactions", txs);

        // 关联工单（通过 materialId 查找）
        if (!mats.isEmpty()) {
            Set<Long> matIds = mats.stream().map(MerchantMaterial::getId).collect(Collectors.toSet());
            List<MerchantWorkOrder> relatedWos = woRepo.findAll().stream()
                    .filter(wo -> matIds.stream().anyMatch(id ->
                            wo.getNotes() != null && wo.getNotes().contains(String.valueOf(id))))
                    .collect(Collectors.toList());
            result.put("workOrders", relatedWos);
        }

        // 质检记录（通过批次号）
        List<MerchantQualityInspection> qcs = qcRepo.findAll().stream()
                .filter(q -> batchNo.equals(q.getMaterialBatchNo()))
                .collect(Collectors.toList());
        result.put("inspections", qcs);

        return result;
    }

    /**
     * 获取所有批次号列表
     */
    public List<String> getBatchNos(Long factoryId) {
        Set<String> batches = new LinkedHashSet<>();
        materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId).stream()
                .filter(m -> m.getBatchNo() != null && !m.getBatchNo().isBlank())
                .forEach(m -> batches.add(m.getBatchNo()));
        txRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId).stream()
                .filter(t -> t.getBatchNo() != null && !t.getBatchNo().isBlank())
                .forEach(t -> batches.add(t.getBatchNo()));
        qcRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId).stream()
                .filter(q -> q.getMaterialBatchNo() != null && !q.getMaterialBatchNo().isBlank())
                .forEach(q -> batches.add(q.getMaterialBatchNo()));
        return new ArrayList<>(batches);
    }

    // ==================== 呆滞物料 ====================

    /**
     * 呆滞物料查询：库存 > 0 且 30 天内无流水
     */
    public List<Map<String, Object>> getStagnantMaterials(Long factoryId, int days) {
        List<MerchantMaterial> mats = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
        LocalDateTime since = LocalDateTime.now().minusDays(days);
        List<Map<String, Object>> result = new ArrayList<>();

        for (MerchantMaterial m : mats) {
            if (m.getCurrentStock() <= 0) continue;
            List<MerchantMaterialTransaction> recent = txRepo.findByMaterialIdOrderByCreatedAtDesc(m.getId());
            boolean hasRecentTx = recent.stream().anyMatch(t -> t.getCreatedAt().isAfter(since));
            if (!hasRecentTx) {
                Map<String, Object> item = new LinkedHashMap<>();
                item.put("material", m);
                item.put("lastTxDate", recent.isEmpty() ? null : recent.get(0).getCreatedAt());
                item.put("stockValue", m.getPurchasePrice() != null
                        ? m.getPurchasePrice().multiply(BigDecimal.valueOf(m.getCurrentStock())) : BigDecimal.ZERO);
                item.put("dormantDays", recent.isEmpty() ? days + 1 :
                        java.time.Duration.between(recent.get(0).getCreatedAt(), LocalDateTime.now()).toDays());
                result.add(item);
            }
        }
        result.sort((a, b) -> Long.compare((Long) b.get("dormantDays"), (Long) a.get("dormantDays")));
        return result;
    }

    // ==================== 外协管理 ====================

    /**
     * 获取外协工序列表
     */
    public List<MerchantWorkOrderProcess> getOutsourceProcesses(Long factoryId) {
        List<MerchantWorkOrder> wos = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        Set<Long> woIds = wos.stream().map(MerchantWorkOrder::getId).collect(Collectors.toSet());
        return processRepo.findAll().stream()
                .filter(p -> woIds.contains(p.getWorkOrderId()))
                .filter(MerchantWorkOrderProcess::isOutsourced)
                .sorted(Comparator.comparing(MerchantWorkOrderProcess::getCreatedAt).reversed())
                .collect(Collectors.toList());
    }

    /**
     * 获取可设为外协的工序列表（该厂工单下所有未外协工序，附工单号）
     */
    public List<Map<String, Object>> getProcessableProcesses(Long factoryId) {
        List<MerchantWorkOrder> wos = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        Map<Long, String> woNoMap = wos.stream()
                .collect(Collectors.toMap(MerchantWorkOrder::getId, MerchantWorkOrder::getWorkOrderNo, (a, b) -> a));
        Set<Long> woIds = wos.stream().map(MerchantWorkOrder::getId).collect(Collectors.toSet());
        return processRepo.findAll().stream()
                .filter(p -> woIds.contains(p.getWorkOrderId()))
                .filter(p -> !p.isOutsourced())
                .sorted(Comparator.comparing(MerchantWorkOrderProcess::getCreatedAt).reversed())
                .map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("id", p.getId());
                    m.put("processName", p.getProcessName());
                    m.put("workOrderNo", woNoMap.getOrDefault(p.getWorkOrderId(), "WO#" + p.getWorkOrderId()));
                    return m;
                })
                .collect(Collectors.toList());
    }

    /**
     * 设置为外协工序
     */
    @Transactional
    public MerchantWorkOrderProcess setOutsource(Long processId, String outsourcedTo, BigDecimal cost) {
        MerchantWorkOrderProcess p = processRepo.findById(processId).orElse(null);
        if (p == null) return null;
        p.setOutsourced(true);
        p.setOutsourcedTo(outsourcedTo);
        p.setOutsourceCost(cost);
        p.setStatus("OUTSOURCED");
        return processRepo.save(p);
    }

    /**
     * 外协完工回厂
     */
    @Transactional
    public MerchantWorkOrderProcess completeOutsource(Long processId, int qty) {
        MerchantWorkOrderProcess p = processRepo.findById(processId).orElse(null);
        if (p == null || !p.isOutsourced()) return null;
        p.setReportedQty(p.getReportedQty() + qty);
        p.setApprovedQty(p.getApprovedQty() + qty);
        p.setStatus("COMPLETED");
        p.setCompletedAt(LocalDateTime.now());
        processRepo.save(p);
        MerchantWorkOrder wo = woRepo.findById(p.getWorkOrderId()).orElse(null);
        if (wo != null) {
            wo.setCompletedQty(wo.getCompletedQty() + qty);
            woRepo.save(wo);
        }
        return p;
    }

    // ==================== 客户档案 ====================

    public List<MerchantCustomer> getCustomers(Long factoryId) {
        return customerRepo.findByFactoryIdOrderByCustomerNameAsc(factoryId);
    }

    @Transactional
    public MerchantCustomer saveCustomer(MerchantCustomer c) {
        return customerRepo.save(c);
    }

    /**
     * 创建返修单 — 从质检不合格或售后发起
     */
    @Transactional
    public MerchantSalesOrder createRepairOrder(Long factoryId, String customerName, String productName,
                                                 int qty, String defectDesc, Long originalOrderId) {
        MerchantSalesOrder so = new MerchantSalesOrder();
        so.setFactoryId(factoryId);
        so.setOrderType("REPAIR");
        so.setCustomerName(customerName);
        so.setProductName(productName + "(返修)");
        so.setQuantity(qty);
        so.setStatus("APPROVED"); // 返修单直接通过
        so.setNotes(defectDesc);
        so = salesOrderRepo.save(so);

        // 自动生成返修工单
        MerchantWorkOrder wo = new MerchantWorkOrder();
        wo.setFactoryId(factoryId);
        wo.setProductName(productName);
        wo.setTotalQty(qty);
        wo.setSourceType("REPAIR");
        wo.setSourceNo(so.getOrderNo());
        wo.setCustomerName(customerName);
        wo.setStatus("PENDING");
        wo.setNotes("返修: " + defectDesc);
        wo = createWorkOrder(wo);
        so.setWorkOrderNo(wo.getWorkOrderNo());
        so.setStatus("IN_PRODUCTION");
        return salesOrderRepo.save(so);
    }

    // ==================== 月度盘点 ====================

    /**
     * 生成盘点列表 — 当前所有库存物料的账面数
     */
    public List<Map<String, Object>> prepareStocktake(Long factoryId) {
        List<MerchantMaterial> mats = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
        List<Map<String, Object>> list = new ArrayList<>();
        for (MerchantMaterial m : mats) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("materialId", m.getId());
            item.put("materialCode", m.getMaterialCode());
            item.put("materialName", m.getMaterialName());
            item.put("category", m.getCategory());
            item.put("bookQty", m.getCurrentStock()); // 账面数
            item.put("actualQty", m.getCurrentStock()); // 实盘数（默认等于账面）
            item.put("diff", 0);
            item.put("unit", m.getUnit());
            list.add(item);
        }
        return list;
    }

    /**
     * 提交盘点结果 — 更新库存并记录差异流水
     */
    @Transactional
    public int submitStocktake(Long factoryId, List<Map<String, Object>> stocktakeData, String operator) {
        int changes = 0;
        for (Map<String, Object> item : stocktakeData) {
            Long mid = Long.valueOf(item.get("materialId").toString());
            int actualQty = Integer.parseInt(item.get("actualQty").toString());
            MerchantMaterial mat = materialRepo.findById(mid).orElse(null);
            if (mat == null) continue;
            int diff = actualQty - mat.getCurrentStock();
            if (diff != 0) {
                recordTransaction(factoryId, mid, "STOCKTAKE", diff, "盘点", operator,
                        "盘点差异: 账面" + mat.getCurrentStock() + "→实盘" + actualQty + "(" + (diff > 0 ? "+" : "") + diff + ")");
                changes++;
            }
        }
        return changes;
    }

    /**
     * 获取订单打印数据
     */
    public Map<String, String> getOrderPrintData(Long orderId) {
        MerchantSalesOrder so = salesOrderRepo.findById(orderId).orElse(null);
        if (so == null) return Map.of();
        Map<String, String> data = new LinkedHashMap<>();
        data.put("orderNo", so.getOrderNo());
        data.put("customerName", so.getCustomerName() != null ? so.getCustomerName() : "");
        data.put("productName", so.getProductName() != null ? so.getProductName() : "");
        data.put("quantity", String.valueOf(so.getQuantity()));
        data.put("quotedPrice", so.getQuotedPrice() != null ? "¥" + so.getQuotedPrice() : "");
        data.put("totalAmount", so.getTotalAmount() != null ? "¥" + so.getTotalAmount() : "");
        data.put("settlementPeriod", so.getSettlementPeriod() != null ? so.getSettlementPeriod() : "");
        data.put("createdAt", so.getCreatedAt() != null ? so.getCreatedAt().toLocalDate().toString() : "");
        data.put("notes", so.getNotes() != null ? so.getNotes() : "");
        return data;
    }

    // ==================== 数据分析报表 ====================

    /**
     * 月度生产趋势 — 过去12个月工单完成数
     */
    public Map<String, Object> getMonthlyProductionTrend(Long factoryId) {
        List<MerchantWorkOrder> all = woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        Map<String, Long> monthly = new LinkedHashMap<>();
        java.time.YearMonth now = java.time.YearMonth.now();
        for (int i = 11; i >= 0; i--) {
            java.time.YearMonth ym = now.minusMonths(i);
            String label = ym.getYear() + "-" + String.format("%02d", ym.getMonthValue());
            long count = all.stream().filter(w -> {
                if (w.getCreatedAt() == null) return false;
                java.time.YearMonth wm = java.time.YearMonth.from(w.getCreatedAt());
                return wm.equals(ym);
            }).count();
            monthly.put(label, count);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("labels", new ArrayList<>(monthly.keySet()));
        r.put("values", new ArrayList<>(monthly.values()));
        return r;
    }

    /**
     * 不良率统计 — 按质检类型
     */
    public Map<String, Object> getDefectStats(Long factoryId) {
        List<MerchantQualityInspection> qcs = qcRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
        Map<String, Object> r = new LinkedHashMap<>();
        Map<String, Integer> byCategory = new LinkedHashMap<>();
        int totalDefective = 0, totalInspected = 0;
        for (MerchantQualityInspection q : qcs) {
            totalInspected += q.getTotalQty();
            totalDefective += q.getDefectiveQty();
            if (q.getDefectCategory() != null) {
                byCategory.merge(q.getDefectCategory(), q.getDefectiveQty(), Integer::sum);
            }
        }
        r.put("totalInspected", totalInspected);
        r.put("totalDefective", totalDefective);
        r.put("defectRate", totalInspected > 0 ? String.format("%.2f%%", totalDefective * 100.0 / totalInspected) : "0%");
        r.put("byCategory", byCategory);
        return r;
    }

    /**
     * 库存价值分布
     */
    public Map<String, Object> getInventoryValue(Long factoryId) {
        List<MerchantMaterial> mats = materialRepo.findByFactoryIdOrderByCategoryAsc(factoryId);
        Map<String, BigDecimal> byCategory = new LinkedHashMap<>();
        BigDecimal total = BigDecimal.ZERO;
        for (MerchantMaterial m : mats) {
            BigDecimal val = m.getPurchasePrice() != null
                    ? m.getPurchasePrice().multiply(BigDecimal.valueOf(m.getCurrentStock()))
                    : BigDecimal.ZERO;
            byCategory.merge(m.getCategory(), val, BigDecimal::add);
            total = total.add(val);
        }
        Map<String, Object> r = new LinkedHashMap<>();
        r.put("total", total);
        r.put("byCategory", byCategory);
        return r;
    }

    /**
     * 生产报表CSV
     */
    /** 生产报表 CSV：UTF-8 BOM（Excel 中文不乱码）+ 中文状态，口径与工单管理页同源。 */
    public String exportProductionCsv(Long factoryId) {
        Map<String, String> statusLabels = Map.of(
                "PENDING", "待排产", "RELEASED", "已下达", "IN_PROCESS", "生产中",
                "COMPLETED", "已完成", "CLOSED", "已关闭", "CANCELLED", "已取消");
        StringBuilder csv = new StringBuilder("\uFEFF");
        csv.append("工单号,产品,数量,完成数,不良数,状态,创建时间\n");
        for (MerchantWorkOrder wo : woRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId)) {
            csv.append(csvCell(wo.getWorkOrderNo())).append(",");
            csv.append(csvCell(wo.getProductName())).append(",");
            csv.append(wo.getTotalQty()).append(",");
            csv.append(wo.getCompletedQty()).append(",");
            csv.append(wo.getDefectiveQty()).append(",");
            csv.append(statusLabels.getOrDefault(nvl(wo.getStatus()), nvl(wo.getStatus(), "未知"))).append(",");
            csv.append(wo.getCreatedAt() != null ? wo.getCreatedAt().toLocalDate().toString() : "").append("\n");
        }
        return csv.toString();
    }

    private static String csvCell(String s) {
        if (s == null) return "";
        String v = s.replace("\"", "\"\"");
        return v.contains(",") || v.contains("\n") || v.contains("\"") ? "\"" + v + "\"" : v;
    }

    // ==================== 库存操作单据（审核流程） ====================

    public List<MerchantInventoryOp> getPendingOps(Long factoryId, String status) {
        if (status != null && !status.isBlank()) {
            return invOpRepo.findByFactoryIdAndStatusOrderByCreatedAtDesc(factoryId, status);
        }
        return invOpRepo.findByFactoryIdOrderByCreatedAtDesc(factoryId);
    }

    @Transactional
    public MerchantInventoryOp createInventoryOp(Long factoryId, String opType, String summary,
                                                  Long materialId, String materialName, int qty,
                                                  String attachments, String remark, String createdBy) {
        MerchantInventoryOp op = new MerchantInventoryOp();
        op.setFactoryId(factoryId);
        op.setOpType(opType);
        op.setOpNo("INV" + System.currentTimeMillis() % 1000000);
        op.setSummary(summary);
        if (materialId != null) op.setMaterialId(materialId);
        op.setMaterialName(materialName);
        op.setQuantity(qty);
        op.setAttachments(attachments);
        op.setRemark(remark);
        op.setCreatedBy(createdBy);
        op.setStatus("PENDING");
        return invOpRepo.save(op);
    }

    @Transactional
    public MerchantInventoryOp approveOp(Long opId, String reviewer, String remark) {
        MerchantInventoryOp op = invOpRepo.findById(opId).orElse(null);
        if (op == null || !"PENDING".equals(op.getStatus())) return op;
        op.setStatus("APPROVED");
        op.setReviewedBy(reviewer);
        op.setReviewRemark(remark);
        op.setReviewedAt(LocalDateTime.now());
        invOpRepo.save(op);
        // 审核通过后自动执行库存操作
        if (op.getMaterialId() != null && op.getMaterialId() > 0) {
            recordTransaction(op.getFactoryId(), op.getMaterialId(), op.getOpType(),
                    op.getQuantity(), op.getOpNo(), "审核:" + reviewer,
                    op.getSummary() != null ? op.getSummary() : op.getOpType());
        }
        return op;
    }

    @Transactional
    public MerchantInventoryOp rejectOp(Long opId, String reviewer, String remark) {
        MerchantInventoryOp op = invOpRepo.findById(opId).orElse(null);
        if (op == null) return null;
        op.setStatus("REJECTED");
        op.setReviewedBy(reviewer);
        op.setReviewRemark(remark);
        op.setReviewedAt(LocalDateTime.now());
        return invOpRepo.save(op);
    }
}
