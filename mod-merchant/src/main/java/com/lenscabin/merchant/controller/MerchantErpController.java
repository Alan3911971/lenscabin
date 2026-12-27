package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.MerchantBomItemRepository;
import com.lenscabin.common.repository.MerchantCustomerRepository;
import com.lenscabin.common.repository.MerchantMaterialRepository;
import com.lenscabin.common.repository.MerchantWorkOrderProcessRepository;
import com.lenscabin.common.repository.MerchantWorkOrderRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.saas.service.ErpAiAgentService;
import com.lenscabin.saas.service.MerchantErpService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@Controller
@RequestMapping("/merchant/erp")
public class MerchantErpController {

    private final MerchantErpService erpService;
    private final MerchantWorkOrderRepository woRepo;
    private final MerchantWorkOrderProcessRepository processRepo;
    private final MerchantMaterialRepository materialRepo;
    private final MerchantBomItemRepository bomRepo;
    private final MerchantCustomerRepository customerRepo;
    private final ErpAiAgentService aiAgent;
    private final SpectacleOrderRepository orderRepo;
    private final StoreRepository storeRepo;

    public MerchantErpController(MerchantErpService erpService,
                                  MerchantWorkOrderRepository woRepo,
                                  MerchantWorkOrderProcessRepository processRepo,
                                  MerchantMaterialRepository materialRepo,
                                  MerchantBomItemRepository bomRepo,
                                  MerchantCustomerRepository customerRepo,
                                  ErpAiAgentService aiAgent,
                                  SpectacleOrderRepository orderRepo,
                                  StoreRepository storeRepo) {
        this.erpService = erpService;
        this.woRepo = woRepo;
        this.processRepo = processRepo;
        this.materialRepo = materialRepo;
        this.bomRepo = bomRepo;
        this.customerRepo = customerRepo;
        this.aiAgent = aiAgent;
        this.orderRepo = orderRepo;
        this.storeRepo = storeRepo;
    }

    // ===== 物料库存 =====
    /** 物料分类中文名（与 erp/materials.html 筛选下拉、bom 页口径一致）。 */
    private static final Map<String, String> MATERIAL_CATEGORY_LABELS = new LinkedHashMap<>();
    static {
        MATERIAL_CATEGORY_LABELS.put("RAW_FRAME", "镜框原料");
        MATERIAL_CATEGORY_LABELS.put("LENS_BLANK", "镜片毛坯");
        MATERIAL_CATEGORY_LABELS.put("HARDWARE", "五金辅料");
        MATERIAL_CATEGORY_LABELS.put("SEMI_FINISHED", "半成品");
        MATERIAL_CATEGORY_LABELS.put("FINISHED", "成品");
        MATERIAL_CATEGORY_LABELS.put("DEFECTIVE", "不良品");
    }

    /** 库存健康五档：OK 充足 / LOW 偏低 / CRITICAL 告急 / EMPTY 零库存 / NO_MIN 未设预警。 */
    private static final String[][] MATERIAL_HEALTH_DEFS = {
            {"OK", "充足"}, {"LOW", "偏低"}, {"CRITICAL", "告急"},
            {"EMPTY", "零库存"}, {"NO_MIN", "未设预警"}
    };

    private static String materialHealth(MerchantMaterial m) {
        int min = m.getMinStock();
        int stock = m.getCurrentStock();
        if (min <= 0) return "NO_MIN";
        if (stock <= 0) return "EMPTY";
        if (stock * 2 <= min) return "CRITICAL";
        if (stock <= min) return "LOW";
        return "OK";
    }

    /**
     * 物料库存看板：指标卡、五档健康分布、分类/库位分布、待补货与近期流水均按本厂全量统计，
     * 不受下方清单筛选影响；清单支持分类 + 健康档 + 关键词。
     */
    @GetMapping("/materials")
    public String materials(String category, String health, String q, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantMaterial> all = erpService.getMaterials(fId, null);
        List<MerchantMaterialTransaction> allTx = erpService.getTransactions(fId, null);

        long totalStock = 0;
        BigDecimal inventoryValue = BigDecimal.ZERO;
        Map<Long, String> healthMap = new LinkedHashMap<>();
        Map<Long, Integer> stockPct = new LinkedHashMap<>();
        Map<String, Long> healthCount = new LinkedHashMap<>();
        Map<String, long[]> categoryAgg = new LinkedHashMap<>();  // [种类数, 库存量]
        Map<String, long[]> locationAgg = new LinkedHashMap<>();
        for (MerchantMaterial m : all) {
            String h = materialHealth(m);
            healthMap.put(m.getId(), h);
            stockPct.put(m.getId(), m.getMinStock() <= 0 ? 100
                    : Math.min(100, (int) Math.round(m.getCurrentStock() * 100.0 / (m.getMinStock() * 2.0))));
            healthCount.merge(h, 1L, Long::sum);
            totalStock += m.getCurrentStock();
            if (m.getPurchasePrice() != null) {
                inventoryValue = inventoryValue.add(m.getPurchasePrice().multiply(BigDecimal.valueOf(m.getCurrentStock())));
            }
            String cat = MATERIAL_CATEGORY_LABELS.getOrDefault(nvl(m.getCategory()), nvl(m.getCategory(), "未分类"));
            if (cat.isEmpty()) cat = "未分类";
            long[] cp = categoryAgg.computeIfAbsent(cat, k -> new long[2]);
            cp[0]++; cp[1] += m.getCurrentStock();
            String loc = nvl(m.getLocation()).isEmpty() ? "未分配库位" : m.getLocation();
            long[] lp = locationAgg.computeIfAbsent(loc, k -> new long[2]);
            lp[0]++; lp[1] += m.getCurrentStock();
        }
        List<MiStage> stages = new ArrayList<>();
        for (String[] def : MATERIAL_HEALTH_DEFS) {
            long c = healthCount.getOrDefault(def[0], 0L);
            long s = all.stream().filter(m -> def[0].equals(healthMap.get(m.getId())))
                    .mapToLong(MerchantMaterial::getCurrentStock).sum();
            stages.add(new MiStage(def[0], def[1], c, s));
        }
        List<MiBucket> categoryBuckets = new ArrayList<>();
        categoryAgg.forEach((name, p) -> categoryBuckets.add(new MiBucket(name, p[0], p[1])));
        categoryBuckets.sort((a, b) -> Long.compare(b.stock, a.stock));
        List<MiBucket> locationBuckets = new ArrayList<>();
        locationAgg.forEach((name, p) -> locationBuckets.add(new MiBucket(name, p[0], p[1])));
        locationBuckets.sort((a, b) -> Long.compare(b.stock, a.stock));

        long lowStockCount = healthCount.getOrDefault("LOW", 0L)
                + healthCount.getOrDefault("CRITICAL", 0L) + healthCount.getOrDefault("EMPTY", 0L);
        // 低库存口径：minStock>0 且 currentStock<=minStock（旧 getLowStockAlerts 只查库存 0，会漏报）
        List<MerchantMaterial> alerts = all.stream()
                .filter(m -> m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock())
                .sorted((a, b) -> Integer.compare(b.getMinStock() - b.getCurrentStock(),
                        a.getMinStock() - a.getCurrentStock()))
                .collect(Collectors.toList());
        if (alerts.size() > 6) alerts = alerts.subList(0, 6);

        String kw = q == null ? "" : q.trim().toLowerCase();
        List<MerchantMaterial> materials = all.stream().filter(m -> {
            if (category != null && !category.isBlank() && !category.equals(m.getCategory())) return false;
            if (health != null && !health.isBlank() && !health.equals(healthMap.get(m.getId()))) return false;
            if (!kw.isEmpty()) {
                String hay = String.join(" ", nvl(m.getMaterialCode()), nvl(m.getMaterialName()),
                        nvl(m.getBarcode()), nvl(m.getLocation()), nvl(m.getSupplier()), nvl(m.getSpec()));
                if (!hay.toLowerCase().contains(kw)) return false;
            }
            return true;
        }).collect(Collectors.toList());

        // 行视图模型：把水位百分比 / 健康档 / 中文分类预计算好，避免模板里做 map 查找
        List<MiRow> rows = new ArrayList<>();
        Map<String, String> healthLabels = new LinkedHashMap<>();
        for (String[] def : MATERIAL_HEALTH_DEFS) healthLabels.put(def[0], def[1]);
        for (MerchantMaterial m : materials) {
            String h = healthMap.get(m.getId());
            rows.add(new MiRow(m, stockPct.get(m.getId()), h, healthLabels.getOrDefault(h, h),
                    MATERIAL_CATEGORY_LABELS.getOrDefault(nvl(m.getCategory()), nvl(m.getCategory(), "未分类"))));
        }

        model.addAttribute("materials", materials);
        model.addAttribute("rows", rows);
        model.addAttribute("healthMap", healthMap);
        model.addAttribute("stockPct", stockPct);
        model.addAttribute("stages", stages);
        model.addAttribute("denom", Math.max(1, all.size()));
        model.addAttribute("totalMaterials", all.size());
        model.addAttribute("totalStock", totalStock);
        model.addAttribute("lowStockCount", lowStockCount);
        model.addAttribute("categoryBuckets", categoryBuckets);
        model.addAttribute("locationBuckets", locationBuckets);
        model.addAttribute("alerts", alerts);
        model.addAttribute("recentTx", allTx.size() > 6 ? allTx.subList(0, 6) : allTx);
        model.addAttribute("catLabels", MATERIAL_CATEGORY_LABELS);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("物料总数", all.size()),
                ListStats.stat("库存总量", totalStock + " 件", "accent"),
                ListStats.stat("库存金额", "¥" + inventoryValue.setScale(2, RoundingMode.HALF_UP), "ok"),
                ListStats.stat("低库存预警", lowStockCount, "danger"),
                ListStats.stat("库位数", locationBuckets.size(), "accent")
        ));
        model.addAttribute("category", category);
        model.addAttribute("health", health);
        model.addAttribute("q", q);
        model.addAttribute("pageTitle", "物料库存");
        return "erp/materials";
    }

    /** 物料入库/出库真实写入端点；按 factoryId 校验归属防跨厂越权，盘点仍走 /stocktake。 */
    @PostMapping("/materials/tx")
    public String materialTx(Long materialId, String type, Integer quantity, String remark, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        MerchantMaterial m = materialId == null ? null : materialRepo.findById(materialId).orElse(null);
        if (m == null || !fId.equals(m.getFactoryId())) {
            ra.addFlashAttribute("error", "物料不存在或不属于本厂");
            return "redirect:/merchant/erp/materials";
        }
        if (!("INBOUND".equals(type) || "OUTBOUND".equals(type)) || quantity == null || quantity <= 0) {
            ra.addFlashAttribute("error", "请选择入库或出库，并填写大于 0 的数量");
            return "redirect:/merchant/erp/materials";
        }
        String unit = nvl(m.getUnit(), "件");
        if ("OUTBOUND".equals(type) && quantity > m.getCurrentStock()) {
            ra.addFlashAttribute("error", "出库数量超过当前库存 " + m.getCurrentStock() + " " + unit);
            return "redirect:/merchant/erp/materials";
        }
        erpService.recordTransaction(fId, materialId, type, quantity, null, "管理员",
                (remark == null || remark.isBlank()) ? ("页面" + ("INBOUND".equals(type) ? "入库" : "出库")) : remark);
        ra.addFlashAttribute("success", m.getMaterialName()
                + ("INBOUND".equals(type) ? " 已入库 " : " 已出库 ") + quantity + " " + unit);
        return "redirect:/merchant/erp/materials";
    }

    /** 物料看板视图模型（只读聚合，供模板渲染）。 */
    public static class MiStage {
        private final String code;
        private final String label;
        private final long count;
        private final long stock;
        public MiStage(String code, String label, long count, long stock) {
            this.code = code; this.label = label; this.count = count; this.stock = stock;
        }
        public String getCode() { return code; }
        public String getLabel() { return label; }
        public long getCount() { return count; }
        public long getStock() { return stock; }
    }

    public static class MiBucket {
        private final String name;
        private final long count;
        private final long stock;
        public MiBucket(String name, long count, long stock) {
            this.name = name; this.count = count; this.stock = stock;
        }
        public String getName() { return name; }
        public long getCount() { return count; }
        public long getStock() { return stock; }
    }

    /** 物料清单行：预计算水位与健康档，模板只做取值不做 SpEL 容器查找。 */
    public static class MiRow {
        private final MerchantMaterial material;
        private final int pct;
        private final String health;
        private final String healthLabel;
        private final String categoryLabel;
        public MiRow(MerchantMaterial material, int pct, String health, String healthLabel, String categoryLabel) {
            this.material = material; this.pct = pct; this.health = health;
            this.healthLabel = healthLabel; this.categoryLabel = categoryLabel;
        }
        public MerchantMaterial getMaterial() { return material; }
        public int getPct() { return pct; }
        public String getHealth() { return health; }
        public String getHealthLabel() { return healthLabel; }
        public String getCategoryLabel() { return categoryLabel; }
    }

    /** BOM 配方组：一份配方（编号 + 产品）的全部成分行。 */
    public static class BomGroup {
        private final MerchantBomItem head;
        private final List<BomLine> lines;
        private final long qtyTotal;
        private final BigDecimal cost;
        private final List<String> flow;
        private final boolean shortage;
        public BomGroup(MerchantBomItem head, List<BomLine> lines, long qtyTotal,
                       BigDecimal cost, List<String> flow, boolean shortage) {
            this.head = head; this.lines = lines; this.qtyTotal = qtyTotal;
            this.cost = cost; this.flow = flow; this.shortage = shortage;
        }
        public MerchantBomItem getHead() { return head; }
        public List<BomLine> getLines() { return lines; }
        public long getQtyTotal() { return qtyTotal; }
        public BigDecimal getCost() { return cost; }
        public List<String> getFlow() { return flow; }
        public boolean isShortage() { return shortage; }
    }

    /** BOM 成分行：用量、单价、当前库存、缺料标记都在服务端算好。 */
    public static class BomLine {
        private final MerchantBomItem item;
        private final MerchantMaterial material;
        private final int need;
        private final BigDecimal price;
        private final int stock;
        private final String categoryLabel;
        private final boolean lack;
        private final String unit;
        public BomLine(MerchantBomItem item, MerchantMaterial material, int need, BigDecimal price,
                       int stock, String categoryLabel, boolean lack, String unit) {
            this.item = item; this.material = material; this.need = need; this.price = price;
            this.stock = stock; this.categoryLabel = categoryLabel; this.lack = lack; this.unit = unit;
        }
        public MerchantBomItem getItem() { return item; }
        public MerchantMaterial getMaterial() { return material; }
        public int getNeed() { return need; }
        public BigDecimal getPrice() { return price; }
        public int getStock() { return stock; }
        public String getCategoryLabel() { return categoryLabel; }
        public boolean isLack() { return lack; }
        public String getUnit() { return unit; }
        public BigDecimal getLineCost() { return price.multiply(BigDecimal.valueOf(need)); }
    }

    @PostMapping("/materials/create")
    public String createMaterial(MerchantMaterial m, RedirectAttributes ra) {
        m.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.createMaterial(m);
        ra.addFlashAttribute("success", "物料创建成功");
        return "redirect:/merchant/erp/materials";
    }

    @GetMapping("/materials/{id}")
    public String materialDetail(@PathVariable Long id, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        MerchantMaterial found = materialRepo.findById(id).orElse(null);
        MerchantMaterial m = (found != null && fId.equals(found.getFactoryId())) ? found : null;
        model.addAttribute("m", m);
        if (m != null) {
            String h = materialHealth(m);
            String label = "充足";
            for (String[] def : MATERIAL_HEALTH_DEFS) {
                if (def[0].equals(h)) { label = def[1]; break; }
            }
            model.addAttribute("health", h);
            model.addAttribute("healthLabel", label);
            model.addAttribute("gap", Math.max(0, m.getMinStock() - m.getCurrentStock()));
            model.addAttribute("inventoryValue", m.getPurchasePrice() == null ? "—"
                    : "¥" + m.getPurchasePrice().multiply(BigDecimal.valueOf(m.getCurrentStock()))
                            .setScale(2, RoundingMode.HALF_UP));
            model.addAttribute("categoryLabel",
                    MATERIAL_CATEGORY_LABELS.getOrDefault(nvl(m.getCategory()), nvl(m.getCategory(), "未分类")));
        }
        model.addAttribute("txs", erpService.getTransactions(fId, id));
        model.addAttribute("pageTitle", "物料详情");
        return "erp/material-detail";
    }

    @PostMapping("/materials/update")
    public String updateMaterial(MerchantMaterial m, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (m.getId() == null) {
            ra.addFlashAttribute("error", "缺少物料 ID");
            return "redirect:/merchant/erp/materials";
        }
        MerchantMaterial existing = materialRepo.findById(m.getId()).orElse(null);
        if (existing == null || !fId.equals(existing.getFactoryId())) {
            ra.addFlashAttribute("error", "物料不存在或不属于本厂");
            return "redirect:/merchant/erp/materials";
        }
        existing.setMaterialName(m.getMaterialName());
        existing.setCategory(m.getCategory());
        existing.setSpec(m.getSpec());
        existing.setUnit(m.getUnit());
        existing.setPurchasePrice(m.getPurchasePrice());
        existing.setMinStock(m.getMinStock());
        existing.setLocation(m.getLocation());
        existing.setBarcode(m.getBarcode());
        existing.setSupplier(m.getSupplier());
        existing.setBatchNo(m.getBatchNo());
        if (m.getStatus() != null && !m.getStatus().isBlank()) existing.setStatus(m.getStatus());
        materialRepo.save(existing);
        ra.addFlashAttribute("success", "物料已更新");
        return "redirect:/merchant/erp/materials/" + m.getId();
    }

    // @PostMapping("/materials/tx") -- removed: txList is a view operation, GET only

    @GetMapping("/materials/tx")
    public String txList(Long materialId, Model model) {
        List<MerchantMaterialTransaction> txs = erpService.getTransactions(MerchantSessionUtils.currentFactoryId(), materialId);
        model.addAttribute("txs", txs);
        // 指标卡统计口径：当前范围全量流水（非分页/非当前页）
        long inboundCount = txs.stream().filter(t -> "INBOUND".equals(t.getType())).count();
        long outboundCount = txs.stream().filter(t -> "OUTBOUND".equals(t.getType())).count();
        int netQty = txs.stream().mapToInt(MerchantMaterialTransaction::getQuantity).sum();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("流水总数", txs.size()),
                ListStats.stat("入库笔数", inboundCount, "ok"),
                ListStats.stat("出库笔数", outboundCount, "warn"),
                ListStats.stat("净变动", (netQty > 0 ? "+" : "") + netQty, "accent")
        ));
        model.addAttribute("pageTitle", "物料流水");
        return "erp/material-tx";
    }

    // ===== BOM =====
    /** 标准眼镜生产工序（与 MerchantErpService.initProcesses 一致），供 BOM 工序流程选择。 */
    private static final String[][] BOM_PROCESS_OPTIONS = {
            {"STAMPING", "冲压"}, {"POLISHING", "抛光"}, {"PLATING", "电镀"},
            {"PAINTING", "喷漆"}, {"ASSEMBLY", "组装"}, {"EDGING", "磨边"}
    };

    /**
     * BOM 配方看板：指标卡、配方组、用量结构、缺料分析均按本厂全量 BOM 统计，
     * 不受下方筛选影响。BOM 明细天然是「同一配方多行成分」，故按 bomCode + productName 分组呈现。
     */
    @GetMapping("/bom")
    public String bomList(String q, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantBomItem> all = erpService.getBoms(fId);
        List<MerchantMaterial> materials = erpService.getMaterials(fId, null);
        Map<Long, MerchantMaterial> matById = new LinkedHashMap<>();
        for (MerchantMaterial m : materials) matById.put(m.getId(), m);

        // 配方组：同一 bomCode + 产品名 视为一份配方
        Map<String, List<MerchantBomItem>> groupMap = new LinkedHashMap<>();
        for (MerchantBomItem b : all) {
            String key = nvl(b.getBomCode()) + "" + nvl(b.getProductName());
            groupMap.computeIfAbsent(key, k -> new ArrayList<>()).add(b);
        }
        List<BomGroup> groups = new ArrayList<>();
        Map<String, long[]> catAgg = new LinkedHashMap<>();   // [配方数, 用量数]
        BigDecimal totalCost = BigDecimal.ZERO;
        int shortageCount = 0;
        int withFlow = 0;
        for (List<MerchantBomItem> items : groupMap.values()) {
            MerchantBomItem head = items.get(0);
            List<BomLine> lines = new ArrayList<>();
            long qtyTotal = 0;
            BigDecimal cost = BigDecimal.ZERO;
            boolean shortage = false;
            List<String> flow = flowLabels(parseProcessFlow(head.getProcessFlow()));
            for (MerchantBomItem b : items) {
                MerchantMaterial m = matById.get(b.getMaterialId());
                int need = b.getQuantity();
                qtyTotal += need;
                BigDecimal price = m != null && m.getPurchasePrice() != null ? m.getPurchasePrice() : BigDecimal.ZERO;
                cost = cost.add(price.multiply(BigDecimal.valueOf(need)));
                int stock = m != null ? m.getCurrentStock() : 0;
                String cat = m != null
                        ? MATERIAL_CATEGORY_LABELS.getOrDefault(nvl(m.getCategory()), nvl(m.getCategory(), "未分类"))
                        : "未建档物料";
                long[] cp = catAgg.computeIfAbsent(cat, k -> new long[2]);
                cp[0]++; cp[1] += need;
                boolean lack = m != null && m.getMinStock() > 0 && stock < need;
                if (lack) shortage = true;
                lines.add(new BomLine(b, m, need, price, stock, cat, lack,
                        m != null ? m.getUnit() : nvl(b.getUnit(), "件")));
            }
            if (shortage) shortageCount++;
            if (!flow.isEmpty()) withFlow++;
            totalCost = totalCost.add(cost);
            groups.add(new BomGroup(head, lines, qtyTotal, cost, flow, shortage));
        }
        groups.sort((a, b) -> Long.compare(b.lines.size(), a.lines.size()));

        List<MiBucket> catBuckets = new ArrayList<>();
        catAgg.forEach((name, p) -> catBuckets.add(new MiBucket(name, p[0], p[1])));
        catBuckets.sort((a, b) -> Long.compare(b.stock, a.stock));
        long maxCatStock = catBuckets.isEmpty() ? 0 : catBuckets.get(0).getStock();

        String kw = q == null ? "" : q.trim().toLowerCase();
        List<BomGroup> filtered = groups.stream().filter(g -> {
            if (kw.isEmpty()) return true;
            String hay = String.join(" ", nvl(g.head.getBomCode()), nvl(g.head.getProductName()));
            for (BomLine l : g.lines) {
                hay = hay + " " + nvl(l.item.getMaterialName());
            }
            return hay.toLowerCase().contains(kw);
        }).collect(Collectors.toList());

        List<MerchantBomItem> bomFlat = all;
        model.addAttribute("groups", filtered);
        model.addAttribute("boms", bomFlat);
        model.addAttribute("materials", materials);
        model.addAttribute("matById", matById);
        model.addAttribute("categoryBuckets", catBuckets);
        model.addAttribute("maxCatStock", maxCatStock);
        model.addAttribute("processOptions", BOM_PROCESS_OPTIONS);
        model.addAttribute("q", q);
        model.addAttribute("totalGroups", groups.size());
        model.addAttribute("totalLines", all.size());
        model.addAttribute("shortageCount", shortageCount);
        model.addAttribute("withFlowCount", withFlow);
        model.addAttribute("totalCost", "¥" + totalCost.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("配方数", groups.size()),
                ListStats.stat("配方成分行", all.size(), "accent"),
                ListStats.stat("单套成本", "¥" + totalCost.setScale(2, RoundingMode.HALF_UP), "ok"),
                ListStats.stat("缺料配方", shortageCount, "danger"),
                ListStats.stat("已配工序", withFlow, "accent"),
                ListStats.stat("可选物料", materials.size(), "accent")
        ));
        model.addAttribute("pageTitle", "BOM配方");
        return "erp/bom";
    }

    /** BOM 配方详情：按 bomCode 取该配方全部成分行。 */
    @GetMapping("/bom/{code}")
    public String bomDetail(@PathVariable String code, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantBomItem> items = erpService.getBoms(fId).stream()
                .filter(b -> code.equals(b.getBomCode()))
                .collect(Collectors.toList());
        List<MerchantMaterial> materials = erpService.getMaterials(fId, null);
        Map<Long, MerchantMaterial> matById = new LinkedHashMap<>();
        for (MerchantMaterial m : materials) matById.put(m.getId(), m);

        List<BomLine> lines = new ArrayList<>();
        long qtyTotal = 0;
        BigDecimal cost = BigDecimal.ZERO;
        boolean shortage = false;
        for (MerchantBomItem b : items) {
            MerchantMaterial m = matById.get(b.getMaterialId());
            int need = b.getQuantity();
            qtyTotal += need;
            BigDecimal price = m != null && m.getPurchasePrice() != null ? m.getPurchasePrice() : BigDecimal.ZERO;
            cost = cost.add(price.multiply(BigDecimal.valueOf(need)));
            int stock = m != null ? m.getCurrentStock() : 0;
            String cat = m != null
                    ? MATERIAL_CATEGORY_LABELS.getOrDefault(nvl(m.getCategory()), nvl(m.getCategory(), "未分类"))
                    : "未建档物料";
            boolean lack = m != null && m.getMinStock() > 0 && stock < need;
            if (lack) shortage = true;
            lines.add(new BomLine(b, m, need, price, stock, cat, lack, m != null ? m.getUnit() : nvl(b.getUnit(), "件")));
        }
        List<String> flow = items.isEmpty() ? List.of() : flowLabels(parseProcessFlow(items.get(0).getProcessFlow()));
        MerchantBomItem head = items.isEmpty() ? null : items.get(0);

        model.addAttribute("head", head);
        model.addAttribute("lines", lines);
        model.addAttribute("flow", flow);
        model.addAttribute("qtyTotal", qtyTotal);
        model.addAttribute("cost", "¥" + cost.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("shortage", shortage);
        model.addAttribute("processOptions", BOM_PROCESS_OPTIONS);
        model.addAttribute("materials", materials);
        model.addAttribute("pageTitle", "配方详情");
        return "erp/bom-detail";
    }

    /**
     * 保存配方：一次提交「配方头 + 多行成分」。
     * materialName / unit 由物料档案自动带出，避免明细里出现空物料名。
     */
    @PostMapping("/bom/save")
    public String saveBom(@RequestParam(required = false) String bomCode,
                          @RequestParam(required = false) String productName,
                          @RequestParam(required = false) List<Long> materialIds,
                          @RequestParam(required = false) List<Integer> quantities,
                          @RequestParam(required = false) String processFlow,
                          RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (bomCode == null || bomCode.isBlank()) {
            ra.addFlashAttribute("error", "请填写配方编号");
            return "redirect:/merchant/erp/bom";
        }
        if (materialIds == null || materialIds.isEmpty()) {
            ra.addFlashAttribute("error", "请至少添加一行物料成分");
            return "redirect:/merchant/erp/bom";
        }
        Map<Long, MerchantMaterial> matById = new LinkedHashMap<>();
        for (MerchantMaterial m : erpService.getMaterials(fId, null)) matById.put(m.getId(), m);

        // 同编号旧成分行先清掉再整体重建，保证「配方头 + 成分行」一致
        for (MerchantBomItem old : erpService.getBoms(fId)) {
            if (bomCode.equals(old.getBomCode())) erpService.deleteBom(old.getId());
        }
        int saved = 0;
        for (int i = 0; i < materialIds.size(); i++) {
            Long mid = materialIds.get(i);
            if (mid == null) continue;
            MerchantMaterial m = matById.get(mid);
            if (m == null) continue;
            int qty = (quantities != null && i < quantities.size() && quantities.get(i) != null)
                    ? quantities.get(i) : 1;
            if (qty <= 0) qty = 1;
            MerchantBomItem b = new MerchantBomItem();
            b.setFactoryId(fId);
            b.setBomCode(bomCode.trim());
            b.setProductName(productName == null || productName.isBlank() ? null : productName.trim());
            b.setMaterialId(mid);
            b.setMaterialName(m.getMaterialName());
            b.setQuantity(qty);
            b.setUnit(m.getUnit());
            b.setProcessFlow(processFlow == null || processFlow.isBlank() ? null : processFlow.trim());
            b.setStatus("ACTIVE");
            erpService.saveBom(b);
            saved++;
        }
        ra.addFlashAttribute("success", saved > 0
                ? "配方「" + bomCode.trim() + "」已保存，共 " + saved + " 行成分"
                : "配方成分均未匹配到物料档案，未保存");
        return "redirect:/merchant/erp/bom";
    }

    /** 解析 BOM 工序流程（JSON 数组或逗号分隔），容错非法输入。 */
    private static List<String> parseProcessFlow(String raw) {
        if (raw == null || raw.isBlank()) return List.of();
        String s = raw.trim();
        List<String> out = new ArrayList<>();
        if (s.startsWith("[")) {
            for (String part : s.replace("[", "").replace("]", "").split(",")) {
                String v = part.replace("\"", "").trim();
                if (!v.isEmpty()) out.add(v);
            }
        } else {
            for (String part : s.split(",")) {
                String v = part.replace("\"", "").trim();
                if (!v.isEmpty()) out.add(v);
            }
        }
        return out;
    }

    /** 工序代码 → 中文名。 */
    private static String processLabel(String code) {
        for (String[] p : BOM_PROCESS_OPTIONS) if (p[0].equals(code)) return p[1];
        return code;
    }

    /** 工序代码列表 → 中文名列表（模板只渲染中文，不暴露内部代码）。 */
    private static List<String> flowLabels(List<String> codes) {
        List<String> out = new ArrayList<>();
        for (String c : codes) out.add(processLabel(c));
        return out;
    }

    // ===== 工单 =====
    /**
     * 工单管理看板：指标卡、五阶段流水线、工序负荷、交期与质量异常均按本厂全量工单统计，
     * 不受下方队列筛选影响；队列默认仅列在制工单（待排产 / 已下达 / 生产中）。
     */
    @GetMapping("/work-orders")
    public String workOrders(String status, String priority, String q, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantWorkOrder> allOrders = erpService.getWorkOrders(fId, null);
        LocalDate today = LocalDate.now();

        Map<String, Long> statusCount = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) {
            statusCount.merge(nvl(o.getStatus(), "PENDING"), 1L, Long::sum);
        }
        long pending = statusCount.getOrDefault("PENDING", 0L);
        long released = statusCount.getOrDefault("RELEASED", 0L);
        long inProcess = statusCount.getOrDefault("IN_PROCESS", 0L);
        long completed = statusCount.getOrDefault("COMPLETED", 0L);
        long closed = statusCount.getOrDefault("CLOSED", 0L);
        long cancelled = statusCount.getOrDefault("CANCELLED", 0L);
        long urgent = allOrders.stream().filter(o -> "URGENT".equals(o.getPriority())).count();

        String[][] stageDefs = {
                {"PENDING", "待排产"}, {"RELEASED", "已下达"}, {"IN_PROCESS", "生产中"},
                {"COMPLETED", "已完成"}, {"CLOSED", "已关闭"}
        };
        List<WoStage> stages = new ArrayList<>();
        for (String[] def : stageDefs) {
            stages.add(new WoStage(def[0], def[1], statusCount.getOrDefault(def[0], 0L)));
        }
        long active = pending + released + inProcess;

        String effectiveStatus = (status == null || status.isBlank()) ? "ACTIVE" : status;
        String kw = q == null ? "" : q.trim().toLowerCase();
        List<MerchantWorkOrder> orders = allOrders.stream().filter(o -> {
            String st = nvl(o.getStatus(), "PENDING");
            if ("ACTIVE".equals(effectiveStatus)) {
                if (!("PENDING".equals(st) || "RELEASED".equals(st) || "IN_PROCESS".equals(st))) return false;
            } else if (!"ALL".equals(effectiveStatus) && !effectiveStatus.equals(st)) {
                return false;
            }
            if (priority != null && !priority.isBlank() && !priority.equals(o.getPriority())) return false;
            if (!kw.isEmpty()) {
                String hay = String.join(" ", nvl(o.getWorkOrderNo()), nvl(o.getProductName()),
                        nvl(o.getCustomerName()), nvl(o.getSourceNo()));
                if (!hay.toLowerCase().contains(kw)) return false;
            }
            return true;
        }).collect(Collectors.toList());

        // 批量聚合工序，避免逐单查询；已取消工单不计入工序负荷
        List<Long> activeIds = allOrders.stream()
                .filter(o -> !"CANCELLED".equals(o.getStatus()))
                .map(MerchantWorkOrder::getId).collect(Collectors.toList());
        Map<Long, List<MerchantWorkOrderProcess>> procByWo = new LinkedHashMap<>();
        Map<String, long[]> loadMap = new LinkedHashMap<>();
        if (!activeIds.isEmpty()) {
            for (MerchantWorkOrderProcess p : processRepo.findByWorkOrderIdInOrderByWorkOrderIdAscProcessSeqAsc(activeIds)) {
                procByWo.computeIfAbsent(p.getWorkOrderId(), k -> new ArrayList<>()).add(p);
                String pname = (p.getProcessName() != null && !p.getProcessName().isBlank())
                        ? p.getProcessName() : p.getProcessType();
                long[] pair = loadMap.computeIfAbsent(pname, k -> new long[2]);
                if ("COMPLETED".equals(p.getStatus())) pair[1]++; else pair[0]++;
            }
        }
        List<WoLoad> loads = new ArrayList<>();
        loadMap.forEach((name, pair) -> loads.add(new WoLoad(name, pair[0], pair[1])));
        loads.sort((a, b) -> Long.compare(b.remaining, a.remaining));

        Map<Long, WoProgress> progressMap = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) {
            List<MerchantWorkOrderProcess> ps = procByWo.getOrDefault(o.getId(), List.of());
            int done = (int) ps.stream().filter(p -> "COMPLETED".equals(p.getStatus())).count();
            String now = ps.stream().filter(p -> !"COMPLETED".equals(p.getStatus()))
                    .findFirst().map(p -> p.getProcessName() != null ? p.getProcessName() : p.getProcessType())
                    .orElse("");
            progressMap.put(o.getId(), new WoProgress(done, ps.size(), now));
        }

        // 交期与质量异常：紧急 / 逾期 / 有不良品，仅列未完结工单
        List<MerchantWorkOrder> alerts = allOrders.stream()
                .filter(o -> !"COMPLETED".equals(o.getStatus()) && !"CLOSED".equals(o.getStatus())
                        && !"CANCELLED".equals(o.getStatus()))
                .filter(o -> "URGENT".equals(o.getPriority())
                        || (o.getScheduledDate() != null && o.getScheduledDate().isBefore(today))
                        || o.getDefectiveQty() > 0)
                .collect(Collectors.toList());
        long overdue = alerts.stream()
                .filter(o -> o.getScheduledDate() != null && o.getScheduledDate().isBefore(today)).count();

        Map<String, Long> sourceMap = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) {
            sourceMap.merge(nvl(o.getSourceType(), "直接创建"), 1L, Long::sum);
        }
        List<WoSource> sources = new ArrayList<>();
        sourceMap.forEach((k, v) -> sources.add(new WoSource(k, v)));
        sources.sort((a, b) -> Long.compare(b.count, a.count));

        model.addAttribute("orders", orders);
        model.addAttribute("progressMap", progressMap);
        model.addAttribute("stages", stages);
        model.addAttribute("today", today);
        model.addAttribute("denom", Math.max(1, allOrders.size()));
        model.addAttribute("totalOrders", allOrders.size());
        model.addAttribute("activeCount", active);
        model.addAttribute("cancelledCount", cancelled);
        model.addAttribute("overdueCount", overdue);
        model.addAttribute("loads", loads);
        model.addAttribute("alerts", alerts.size() > 6 ? alerts.subList(0, 6) : alerts);
        model.addAttribute("sources", sources);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("工单总数", allOrders.size()),
                ListStats.stat("待排产", pending + released, "warn"),
                ListStats.stat("生产中", inProcess, "accent"),
                ListStats.stat("已完成", completed + closed, "ok"),
                ListStats.stat("紧急工单", urgent, "danger")
        ));
        model.addAttribute("status", effectiveStatus);
        model.addAttribute("priority", priority);
        model.addAttribute("q", q);
        model.addAttribute("pageTitle", "工单管理");
        return "erp/work-orders";
    }

    private static String nvl(String s) { return s == null ? "" : s; }
    private static String nvl(String s, String fallback) {
        return (s == null || s.isBlank()) ? fallback : s;
    }

    /** 工单下达 / 完工 / 关闭；按 factoryId 校验归属，防止跨厂越权。 */
    @PostMapping("/work-orders/batch-status")
    public String batchWoStatus(@RequestParam(required = false) String status,
                                @RequestParam(required = false) List<Long> ids,
                                RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (ids == null || ids.isEmpty() || status == null
                || !("RELEASED".equals(status) || "COMPLETED".equals(status) || "CLOSED".equals(status))) {
            ra.addFlashAttribute("error", "请选择工单与合法的目标状态");
            return "redirect:/merchant/erp/work-orders";
        }
        int n = 0;
        for (Long id : ids) {
            MerchantWorkOrder wo = woRepo.findById(id).orElse(null);
            if (wo == null || !fId.equals(wo.getFactoryId()) || status.equals(wo.getStatus())) continue;
            wo.setStatus(status);
            if ("COMPLETED".equals(status)) wo.setCompletedDate(LocalDate.now());
            woRepo.save(wo);
            n++;
        }
        String label = "RELEASED".equals(status) ? "已下达" : "COMPLETED".equals(status) ? "已完成" : "已关闭";
        ra.addFlashAttribute("success", "已将 " + n + " 张工单更新为「" + label + "」");
        return "redirect:/merchant/erp/work-orders";
    }

    /** 工单看板视图模型（只读聚合，供模板渲染）。 */
    public static class WoStage {
        private final String code;
        private final String label;
        private final long count;
        public WoStage(String code, String label, long count) {
            this.code = code; this.label = label; this.count = count;
        }
        public String getCode() { return code; }
        public String getLabel() { return label; }
        public long getCount() { return count; }
    }

    public static class WoLoad {
        private final String name;
        private final long remaining;
        private final long done;
        public WoLoad(String name, long remaining, long done) {
            this.name = name; this.remaining = remaining; this.done = done;
        }
        public String getName() { return name; }
        public long getRemaining() { return remaining; }
        public long getDone() { return done; }
    }

    public static class WoProgress {
        private final int done;
        private final int total;
        private final String current;
        public WoProgress(int done, int total, String current) {
            this.done = done; this.total = total; this.current = current;
        }
        public int getDone() { return done; }
        public int getTotal() { return total; }
        public String getCurrent() { return current; }
    }

    public static class WoSource {
        private final String label;
        private final long count;
        public WoSource(String label, long count) { this.label = label; this.count = count; }
        public String getLabel() { return label; }
        public long getCount() { return count; }
    }

    @GetMapping("/work-orders/create")
    public String createWoForm(Model model) {
        // BOM 明细是「一份配方多行成分」，配方下拉必须按编号去重，否则同一配方会出现多行
        Map<String, String> recipeMap = new LinkedHashMap<>();
        for (MerchantBomItem b : erpService.getBoms(MerchantSessionUtils.currentFactoryId())) {
            recipeMap.putIfAbsent(b.getBomCode(), nvl(b.getProductName()));
        }
        model.addAttribute("recipes", recipeMap);
        model.addAttribute("boms", erpService.getBoms(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "新建工单");
        return "erp/work-order-form";
    }

    @PostMapping("/work-orders/create")
    public String createWo(MerchantWorkOrder wo, @RequestParam(required = false) String bomCode,
                           RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        wo.setFactoryId(fId);
        // 关联 BOM 时按配方工序流程生成工序；未关联则用默认 6 道眼镜工序
        List<String> flow = List.of();
        if (bomCode != null && !bomCode.isBlank()) {
            MerchantBomItem bom = erpService.getBoms(fId).stream()
                    .filter(b -> bomCode.equals(b.getBomCode()))
                    .findFirst().orElse(null);
            if (bom != null) {
                flow = parseProcessFlow(bom.getProcessFlow());
                if (wo.getProductName() == null || wo.getProductName().isBlank()) {
                    wo.setProductName(bom.getProductName());
                }
            }
        }
        erpService.createWorkOrder(wo, flow);
        ra.addFlashAttribute("success", flow.isEmpty()
                ? "工单创建成功（已生成 6 道标准工序）"
                : "工单创建成功（按配方生成 " + flow.size() + " 道工序）");
        return "redirect:/merchant/erp/work-orders";
    }

    @GetMapping("/work-orders/{id}")
    public String woDetail(@PathVariable Long id, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        model.addAttribute("order", woRepo.findById(id).orElse(null));
        model.addAttribute("processes", erpService.getProcesses(id));
        model.addAttribute("inspections", erpService.getInspections(fId, id));
        model.addAttribute("pageTitle", "工单详情");
        return "erp/work-order-detail";
    }

    @PostMapping("/work-orders/process/report")
    public String reportProcess(Long processId, int qty, String worker,
                                @RequestParam(required = false) String unitPrice,
                                RedirectAttributes ra) {
        BigDecimal price = null;
        if (unitPrice != null && !unitPrice.isBlank()) {
            try {
                price = new BigDecimal(unitPrice.trim());
                if (price.compareTo(BigDecimal.ZERO) < 0) {
                    ra.addFlashAttribute("error", "计件单价不能为负数");
                    return "redirect:/merchant/erp/work-orders";
                }
            } catch (NumberFormatException ex) {
                ra.addFlashAttribute("error", "计件单价请填数字，比如 1.5");
                return "redirect:/merchant/erp/work-orders";
            }
        }
        MerchantWorkOrderProcess p = erpService.reportProcess(processId, qty, worker, price);
        if (p != null) {
            ra.addFlashAttribute("success", "工序报工成功"
                    + (price != null ? "，计件单价 ¥" + price.setScale(2, RoundingMode.HALF_UP).toPlainString() : ""));
            return "redirect:/merchant/erp/work-orders/" + p.getWorkOrderId();
        }
        ra.addFlashAttribute("error", "报工失败");
        return "redirect:/merchant/erp/work-orders";
    }

    // ===== 质检 =====
    /** 质检类型：代码 → 中文名。 */
    private static final Map<String, String> QC_TYPE_LABELS = new LinkedHashMap<>();
    static {
        QC_TYPE_LABELS.put("FIRST", "首检");
        QC_TYPE_LABELS.put("PATROL", "巡检");
        QC_TYPE_LABELS.put("FINAL", "成品检");
    }

    /** 不良分类：代码 → 中文名。 */
    private static final Map<String, String> QC_DEFECT_LABELS = new LinkedHashMap<>();
    static {
        QC_DEFECT_LABELS.put("SCRATCH", "划痕");
        QC_DEFECT_LABELS.put("PRISM", "光度偏差");
        QC_DEFECT_LABELS.put("PLATING", "电镀瑕疵");
        QC_DEFECT_LABELS.put("ASSEMBLY", "装配缺陷");
        QC_DEFECT_LABELS.put("OTHER", "其它");
    }

    /** 质检结论：代码 → 中文名。 */
    private static final Map<String, String> QC_RESULT_LABELS = new LinkedHashMap<>();
    static {
        QC_RESULT_LABELS.put("PASS", "合格");
        QC_RESULT_LABELS.put("FAIL", "不合格");
        QC_RESULT_LABELS.put("REWORK", "返工");
    }

    /**
     * 品质管控看板：三阶段分布、不良分类 Pareto、检验员绩效、工单质量排名均按本厂全量统计，
     * 不受下方筛选影响。
     */
    @GetMapping("/qc")
    public String qcList(Long workOrderId, String type, String result, String category, String q, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantQualityInspection> all = erpService.getInspections(fId, null);
        List<MerchantWorkOrder> allOrders = erpService.getWorkOrders(fId, null);
        Map<Long, MerchantWorkOrder> orderById = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) orderById.put(o.getId(), o);

        // 全量口径指标
        int totalQty = 0, defectiveQty = 0;
        long passCount = 0, failCount = 0, reworkCount = 0;
        Map<String, long[]> typeAgg = new LinkedHashMap<>();   // [检验数, 不良数]
        Map<String, Integer> defectAgg = new LinkedHashMap<>();
        Map<String, long[]> inspectorAgg = new LinkedHashMap<>(); // [检验数, 不良数, 次数]
        for (MerchantQualityInspection qc : all) {
            totalQty += qc.getTotalQty();
            defectiveQty += qc.getDefectiveQty();
            if ("PASS".equals(qc.getResult())) passCount++;
            else if ("FAIL".equals(qc.getResult())) failCount++;
            else if ("REWORK".equals(qc.getResult())) reworkCount++;
            String t = nvl(qc.getInspectionType(), "FIRST");
            long[] ta = typeAgg.computeIfAbsent(t, k -> new long[2]);
            ta[0] += qc.getTotalQty(); ta[1] += qc.getDefectiveQty();
            if (qc.getDefectiveQty() > 0 && qc.getDefectCategory() != null && !qc.getDefectCategory().isBlank()) {
                defectAgg.merge(qc.getDefectCategory(), qc.getDefectiveQty(), Integer::sum);
            }
            if (qc.getInspector() != null && !qc.getInspector().isBlank()) {
                long[] ia = inspectorAgg.computeIfAbsent(qc.getInspector(), k -> new long[3]);
                ia[0] += qc.getTotalQty(); ia[1] += qc.getDefectiveQty(); ia[2]++;
            }
        }
        // 合格率口径：合格件数 / 检验件数（此前误用「合格单数 ÷ 检验件数」，单位错配）
        int goodQty = Math.max(0, totalQty - defectiveQty);
        String passRate = totalQty > 0 ? String.format("%.1f%%", goodQty * 100.0 / totalQty) : "—";
        String defectRate = totalQty > 0 ? String.format("%.2f%%", defectiveQty * 100.0 / totalQty) : "0%";

        List<QcStage> stages = new ArrayList<>();
        for (String[] def : new String[][]{{"FIRST", "首检"}, {"PATROL", "巡检"}, {"FINAL", "成品检"}}) {
            long[] p = typeAgg.getOrDefault(def[0], new long[2]);
            stages.add(new QcStage(def[0], def[1], (int) p[0], (int) p[1],
                    p[0] > 0 ? String.format("%.1f%%", p[1] * 100.0 / p[0]) : "0%"));
        }

        List<QcDefect> defects = new ArrayList<>();
        defectAgg.forEach((k, v) -> defects.add(new QcDefect(
                QC_DEFECT_LABELS.getOrDefault(k, k), v)));
        defects.sort((a, b) -> Integer.compare(b.qty, a.qty));
        int maxDefect = defects.isEmpty() ? 0 : defects.get(0).getQty();

        List<QcInspector> inspectors = new ArrayList<>();
        inspectorAgg.forEach((k, v) -> inspectors.add(new QcInspector(k, (int) v[0], (int) v[1], (int) v[2],
                v[0] > 0 ? String.format("%.1f%%", (v[0] - v[1]) * 100.0 / v[0]) : "—")));
        inspectors.sort((a, b) -> Double.compare(b.rateValue(), a.rateValue()));

        // 工单质量排名：按工单汇总不良
        Map<Long, long[]> woAgg = new LinkedHashMap<>();
        for (MerchantQualityInspection qc : all) {
            long[] a = woAgg.computeIfAbsent(qc.getWorkOrderId(), k -> new long[2]);
            a[0] += qc.getTotalQty(); a[1] += qc.getDefectiveQty();
        }
        List<QcOrderRank> orderRanks = new ArrayList<>();
        for (Map.Entry<Long, long[]> entry : woAgg.entrySet()) {
            Long woId = entry.getKey();
            long[] v = entry.getValue();
            MerchantWorkOrder o = orderById.get(woId);
            orderRanks.add(new QcOrderRank(woId,
                    o != null ? o.getWorkOrderNo() : ("#" + woId),
                    o != null ? o.getProductName() : "工单已删除",
                    (int) v[0], (int) v[1],
                    v[0] > 0 ? String.format("%.1f%%", v[1] * 100.0 / v[0]) : "0%"));
        }
        orderRanks.sort((a, b) -> Double.compare(b.rateValue(), a.rateValue()));
        if (orderRanks.size() > 8) orderRanks = new ArrayList<>(orderRanks.subList(0, 8));

        // 记录行视图模型（工单号、中文标签都在服务端算好）
        List<QcRow> rows = new ArrayList<>();
        String kw = q == null ? "" : q.trim().toLowerCase();
        for (MerchantQualityInspection qc : all) {
            if (workOrderId != null && workOrderId > 0 && !workOrderId.equals(qc.getWorkOrderId())) continue;
            if (type != null && !type.isBlank() && !type.equals(qc.getInspectionType())) continue;
            if (result != null && !result.isBlank() && !result.equals(qc.getResult())) continue;
            if (category != null && !category.isBlank() && !category.equals(qc.getDefectCategory())) continue;
            MerchantWorkOrder o = orderById.get(qc.getWorkOrderId());
            String orderNo = o != null ? o.getWorkOrderNo() : ("#" + qc.getWorkOrderId());
            String productName = o != null ? nvl(o.getProductName()) : "工单已删除";
            if (!kw.isEmpty()) {
                String hay = String.join(" ", qc.getInspectionNo(), orderNo, productName,
                        nvl(qc.getInspector()), nvl(qc.getDefectDescription()), nvl(qc.getMaterialBatchNo()));
                if (!hay.toLowerCase().contains(kw)) continue;
            }
            rows.add(new QcRow(qc, orderNo, productName,
                    QC_TYPE_LABELS.getOrDefault(nvl(qc.getInspectionType(), "FIRST"), nvl(qc.getInspectionType(), "首检")),
                    QC_RESULT_LABELS.getOrDefault(nvl(qc.getResult(), "PASS"), nvl(qc.getResult(), "合格")),
                    qc.getDefectCategory() == null || qc.getDefectCategory().isBlank() ? null
                            : QC_DEFECT_LABELS.getOrDefault(qc.getDefectCategory(), qc.getDefectCategory())));
        }

        model.addAttribute("rows", rows);
        model.addAttribute("inspections", rows);
        model.addAttribute("orders", allOrders);
        model.addAttribute("stages", stages);
        model.addAttribute("defects", defects);
        model.addAttribute("maxDefect", maxDefect);
        model.addAttribute("inspectors", inspectors);
        model.addAttribute("orderRanks", orderRanks);
        model.addAttribute("typeLabels", QC_TYPE_LABELS);
        model.addAttribute("defectLabels", QC_DEFECT_LABELS);
        model.addAttribute("resultLabels", QC_RESULT_LABELS);
        model.addAttribute("totalQty", totalQty);
        model.addAttribute("defectiveQty", defectiveQty);
        model.addAttribute("passRate", passRate);
        model.addAttribute("defectRate", defectRate);
        model.addAttribute("workOrderId", workOrderId);
        model.addAttribute("type", type);
        model.addAttribute("result", result);
        model.addAttribute("category", category);
        model.addAttribute("q", q);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("质检单数", all.size()),
                ListStats.stat("检验件数", totalQty + " 件", "accent"),
                ListStats.stat("不良件数", defectiveQty + " 件", "danger"),
                ListStats.stat("合格率", passRate, "ok"),
                ListStats.stat("不良率", defectRate, "warn"),
                ListStats.stat("待处理结论", failCount + reworkCount, "danger")
        ));
        model.addAttribute("pageTitle", "品质管控");
        return "erp/qc";
    }

    /** 质检详情页：单条质检记录 + 同工单其它质检记录。 */
    @GetMapping("/qc/{id}")
    public String qcDetail(@PathVariable Long id, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        MerchantQualityInspection qc = erpService.getInspections(fId, null).stream()
                .filter(x -> id.equals(x.getId())).findFirst().orElse(null);
        model.addAttribute("qc", qc);
        if (qc != null) {
            MerchantWorkOrder o = erpService.getWorkOrders(fId, null).stream()
                    .filter(w -> w.getId().equals(qc.getWorkOrderId())).findFirst().orElse(null);
            model.addAttribute("order", o);
            model.addAttribute("orderNo", o != null ? o.getWorkOrderNo() : ("#" + qc.getWorkOrderId()));
            model.addAttribute("productName", o != null ? nvl(o.getProductName()) : "工单已删除");
            model.addAttribute("typeLabel", QC_TYPE_LABELS.getOrDefault(nvl(qc.getInspectionType(), "FIRST"), nvl(qc.getInspectionType(), "首检")));
            model.addAttribute("resultLabel", QC_RESULT_LABELS.getOrDefault(nvl(qc.getResult(), "PASS"), nvl(qc.getResult(), "合格")));
            model.addAttribute("defectLabel", qc.getDefectCategory() == null || qc.getDefectCategory().isBlank() ? null
                    : QC_DEFECT_LABELS.getOrDefault(qc.getDefectCategory(), qc.getDefectCategory()));
            model.addAttribute("rate", qc.getTotalQty() > 0
                    ? String.format("%.2f%%", qc.getDefectiveQty() * 100.0 / qc.getTotalQty()) : "0%");
            List<QcRow> siblings = new ArrayList<>();
            for (MerchantQualityInspection x : erpService.getInspections(fId, qc.getWorkOrderId())) {
                MerchantWorkOrder oo = o;
                siblings.add(new QcRow(x, oo != null ? oo.getWorkOrderNo() : ("#" + x.getWorkOrderId()),
                        oo != null ? nvl(oo.getProductName()) : "工单已删除",
                        QC_TYPE_LABELS.getOrDefault(nvl(x.getInspectionType(), "FIRST"), nvl(x.getInspectionType(), "首检")),
                        QC_RESULT_LABELS.getOrDefault(nvl(x.getResult(), "PASS"), nvl(x.getResult(), "合格")),
                        x.getDefectCategory() == null || x.getDefectCategory().isBlank() ? null
                                : QC_DEFECT_LABELS.getOrDefault(x.getDefectCategory(), x.getDefectCategory())));
            }
            model.addAttribute("siblings", siblings);
        }
        model.addAttribute("pageTitle", "质检详情");
        return "erp/qc-detail";
    }

    @PostMapping("/qc/create")
    public String createQc(MerchantQualityInspection qc, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (qc.getWorkOrderId() == null || qc.getWorkOrderId() <= 0) {
            ra.addFlashAttribute("error", "请选择关联工单");
            return "redirect:/merchant/erp/qc";
        }
        MerchantWorkOrder wo = woRepo.findById(qc.getWorkOrderId()).orElse(null);
        if (wo == null || !fId.equals(wo.getFactoryId())) {
            ra.addFlashAttribute("error", "工单不存在或不属于本厂");
            return "redirect:/merchant/erp/qc";
        }
        if (qc.getTotalQty() <= 0) {
            ra.addFlashAttribute("error", "检验数必须大于 0");
            return "redirect:/merchant/erp/qc";
        }
        if (qc.getDefectiveQty() < 0 || qc.getDefectiveQty() > qc.getTotalQty()) {
            ra.addFlashAttribute("error", "不良数不能小于 0，也不能大于检验数");
            return "redirect:/merchant/erp/qc";
        }
        qc.setFactoryId(fId);
        // 结果与不良数联动：不良数为 0 记合格；有不良则按选择记不合格或返工
        if (qc.getResult() == null || qc.getResult().isBlank()) {
            qc.setResult(qc.getDefectiveQty() > 0 ? "FAIL" : "PASS");
        }
        if (qc.getDefectiveQty() == 0) qc.setDefectCategory(null);
        MerchantQualityInspection saved = erpService.createInspection(qc);
        ra.addFlashAttribute("success", saved != null
                ? "质检单「" + saved.getInspectionNo() + "」已保存"
                : "质检记录已保存");
        return "redirect:/merchant/erp/qc?workOrderId=" + qc.getWorkOrderId();
    }

    // ===== 计件工资 =====
    /**
     * 计件工资台账：按工人汇总、按工序拆行，指标恒按本厂全量统计。
     * 月份支持 yyyyMM 与 yyyy-MM，空则默认当前月。
     */
    @GetMapping("/wages")
    public String wages(String month, String worker, String status, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        String m = MerchantErpService.normalizeMonth(month);
        if (m == null) m = MerchantErpService.normalizeMonth(null);
        List<MerchantPieceRateWage> all = erpService.getWages(fId, null);
        List<MerchantPieceRateWage> scoped = erpService.getWages(fId, m);

        // 按工人汇总
        Map<String, List<MerchantPieceRateWage>> byWorker = new LinkedHashMap<>();
        Map<String, BigDecimal> amountByWorker = new LinkedHashMap<>();
        Map<String, long[]> qtyByWorker = new LinkedHashMap<>();
        for (MerchantPieceRateWage w : scoped) {
            String name = nvl(w.getWorkerName(), "未署名");
            byWorker.computeIfAbsent(name, k -> new ArrayList<>()).add(w);
            amountByWorker.merge(name, w.getTotalWage() != null ? w.getTotalWage() : BigDecimal.ZERO, BigDecimal::add);
            qtyByWorker.computeIfAbsent(name, k -> new long[1])[0] += w.getTotalQty();
        }
        // 工序维度分布
        Map<String, BigDecimal> byProcess = new LinkedHashMap<>();
        for (MerchantPieceRateWage w : scoped) {
            String pn = w.getProcessName() != null && !w.getProcessName().isBlank() ? w.getProcessName() : "未指定工序";
            byProcess.merge(pn, w.getTotalWage() != null ? w.getTotalWage() : BigDecimal.ZERO, BigDecimal::add);
        }
        BigDecimal maxProcessAmount = byProcess.values().stream().max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        List<WageBucket> processBuckets = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : byProcess.entrySet()) {
            int pct = maxProcessAmount.compareTo(BigDecimal.ZERO) > 0
                    ? e.getValue().multiply(BigDecimal.valueOf(100))
                            .divide(maxProcessAmount, 0, RoundingMode.HALF_UP).intValue()
                    : 0;
            processBuckets.add(new WageBucket(e.getKey(), e.getValue(), pct));
        }
        processBuckets.sort((a, b) -> b.amount.compareTo(a.amount));

        // 工人排行
        List<WageWorker> workerRanks = new ArrayList<>();
        for (Map.Entry<String, List<MerchantPieceRateWage>> e : byWorker.entrySet()) {
            String name = e.getKey();
            BigDecimal amt = amountByWorker.getOrDefault(name, BigDecimal.ZERO);
            long qty = qtyByWorker.getOrDefault(name, new long[1])[0];
            workerRanks.add(new WageWorker(name, amt, (int) qty, e.getValue().size(),
                    qty > 0 ? amt.divide(BigDecimal.valueOf(qty), 2, RoundingMode.HALF_UP) : BigDecimal.ZERO));
        }
        workerRanks.sort((a, b) -> b.amount.compareTo(a.amount));
        if (workerRanks.size() > 8) workerRanks = new ArrayList<>(workerRanks.subList(0, 8));

        // 筛选后的行
        String kw = worker == null ? "" : worker.trim();
        List<WageRow> rows = new ArrayList<>();
        for (MerchantPieceRateWage w : scoped) {
            if (!kw.isEmpty() && !nvl(w.getWorkerName()).contains(kw)) continue;
            if (status != null && !status.isBlank() && !status.equals(w.getStatus())) continue;
            rows.add(new WageRow(w,
                    "DRAFT".equals(w.getStatus()) ? "待确认"
                            : "CONFIRMED".equals(w.getStatus()) ? "已确认" : "已发放",
                    "PAID".equals(w.getStatus()) ? "ok"
                            : "CONFIRMED".equals(w.getStatus()) ? "brand" : "warn"));
        }

        // 按工人分组的计件台账（筛选后），展开可见工序明细
        List<WageGroup> groups = new ArrayList<>();
        for (Map.Entry<String, List<MerchantPieceRateWage>> e : byWorker.entrySet()) {
            List<WageRow> gr = new ArrayList<>();
            for (MerchantPieceRateWage w : e.getValue()) {
                for (WageRow r : rows) {
                    if (r.getId() != null && r.getId().equals(w.getId())) { gr.add(r); break; }
                }
            }
            if (gr.isEmpty()) continue;
            BigDecimal amt = gr.stream().map(WageRow::getTotalWage)
                    .filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add);
            int qty = gr.stream().mapToInt(WageRow::getTotalQty).sum();
            groups.add(new WageGroup(e.getKey(), amt, qty, gr));
        }
        groups.sort((a, b) -> b.getAmount().compareTo(a.getAmount()));

        // 本月状态泳道：待确认 → 已确认 → 已发放
        long monthDraftCount = scoped.stream().filter(w -> "DRAFT".equals(w.getStatus())).count();
        long monthConfirmedCount = scoped.stream().filter(w -> "CONFIRMED".equals(w.getStatus())).count();
        long monthPaidCount = scoped.stream().filter(w -> "PAID".equals(w.getStatus())).count();
        BigDecimal draftAmt = sumWageByStatus(scoped, "DRAFT");
        BigDecimal confirmedAmt = sumWageByStatus(scoped, "CONFIRMED");
        BigDecimal paidAmt = sumWageByStatus(scoped, "PAID");

        long draftCount = all.stream().filter(w -> "DRAFT".equals(w.getStatus())).count();
        long confirmedCount = all.stream().filter(w -> "CONFIRMED".equals(w.getStatus())).count();
        long paidCount = all.stream().filter(w -> "PAID".equals(w.getStatus())).count();
        BigDecimal totalWage = all.stream()
                .filter(w -> w.getTotalWage() != null)
                .map(MerchantPieceRateWage::getTotalWage)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal monthWage = scoped.stream()
                .filter(w -> w.getTotalWage() != null)
                .map(MerchantPieceRateWage::getTotalWage)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        int monthQty = scoped.stream().mapToInt(MerchantPieceRateWage::getTotalQty).sum();

        model.addAttribute("rows", rows);
        model.addAttribute("wages", rows);
        model.addAttribute("groups", groups);
        model.addAttribute("draftAmt", "¥" + draftAmt.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("confirmedAmt", "¥" + confirmedAmt.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("paidAmt", "¥" + paidAmt.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("monthDraftCount", monthDraftCount);
        model.addAttribute("monthConfirmedCount", monthConfirmedCount);
        model.addAttribute("monthPaidCount", monthPaidCount);
        model.addAttribute("workerRanks", workerRanks);
        model.addAttribute("processBuckets", processBuckets);
        model.addAttribute("maxProcessAmount", maxProcessAmount);
        model.addAttribute("month", m);
        model.addAttribute("monthInput", m.substring(0, 4) + "-" + m.substring(4, 6));
        model.addAttribute("monthLabel", formatMonth(m));
        model.addAttribute("worker", worker);
        model.addAttribute("status", status);
        model.addAttribute("monthWage", "¥" + monthWage.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("monthQty", monthQty);
        model.addAttribute("workerCount", byWorker.size());
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("工资记录总数", all.size()),
                ListStats.stat("待确认", draftCount, "warn"),
                ListStats.stat("已确认", confirmedCount, "accent"),
                ListStats.stat("已发放", paidCount, "ok"),
                ListStats.stat("工资总额", "¥" + totalWage.setScale(2, RoundingMode.HALF_UP), "accent")
        ));
        model.addAttribute("pageTitle", "计件工资");
        return "erp/wages";
    }

    private static BigDecimal sumWageByStatus(List<MerchantPieceRateWage> list, String status) {
        return list.stream().filter(w -> status.equals(w.getStatus()))
                .map(MerchantPieceRateWage::getTotalWage)
                .filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    /** yyyyMM → yyyy年MM月。 */
    private static String formatMonth(String m) {
        if (m == null || m.length() != 6) return "—";
        return m.substring(0, 4) + "年" + m.substring(4, 6) + "月";
    }

    /**
     * 自动计算当月计件工资。同一 (工人,工序) 组合是原地更新而非追加，
     * 重复点击不会让工资翻倍。
     */
    @PostMapping("/wages/calculate")
    public String calcWages(String month, RedirectAttributes ra) {
        String m = MerchantErpService.normalizeMonth(month);
        if (m == null) {
            ra.addFlashAttribute("error", "月份格式不对，请使用 yyyy-MM");
            return "redirect:/merchant/erp/wages";
        }
        var wages = erpService.calculateMonthlyWages(MerchantSessionUtils.currentFactoryId(), m);
        BigDecimal sum = wages.stream()
                .filter(w -> w.getTotalWage() != null)
                .map(MerchantPieceRateWage::getTotalWage)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        ra.addFlashAttribute("success", wages.isEmpty()
                ? formatMonth(m) + " 没有可计件的已完工序（需先报工并设置计件单价）"
                : formatMonth(m) + " 已计算 " + wages.size() + " 条计件记录，合计 ¥"
                        + sum.setScale(2, RoundingMode.HALF_UP) + "（重复计算不会重复累加）");
        return "redirect:/merchant/erp/wages?month=" + m;
    }

    /** 工资状态流转：待确认 → 已确认 → 已发放。 */
    @PostMapping("/wages/status")
    public String wageStatus(Long id, String target, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (id == null || target == null || target.isBlank()) {
            ra.addFlashAttribute("error", "缺少工资记录或目标状态");
            return "redirect:/merchant/erp/wages";
        }
        if (!("DRAFT".equals(target) || "CONFIRMED".equals(target) || "PAID".equals(target))) {
            ra.addFlashAttribute("error", "非法状态：" + target);
            return "redirect:/merchant/erp/wages";
        }
        MerchantPieceRateWage w = erpService.getWages(fId, null).stream()
                .filter(x -> id.equals(x.getId())).findFirst().orElse(null);
        if (w == null) {
            ra.addFlashAttribute("error", "工资记录不存在或不属于本厂");
            return "redirect:/merchant/erp/wages";
        }
        // 状态只能向前推进，不能从已发放退回
        if ("PAID".equals(w.getStatus()) && !"PAID".equals(target)) {
            ra.addFlashAttribute("error", "已发放的工资不能退回");
            return "redirect:/merchant/erp/wages";
        }
        w.setStatus(target);
        erpService.saveWage(w);
        String label = "CONFIRMED".equals(target) ? "已确认" : "PAID".equals(target) ? "已发放" : "退回待确认";
        ra.addFlashAttribute("success", "「" + nvl(w.getWorkerName(), "未署名") + " · "
                + nvl(w.getProcessName(), "未指定工序") + "」" + label);
        return "redirect:/merchant/erp/wages?month=" + (w.getMonth() == null ? "" : w.getMonth());
    }

    // ===== 客户详情 =====
    @GetMapping("/customers/{id}")
    public String customerDetail(@PathVariable Long id, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        MerchantCustomer found = customerRepo.findById(id).orElse(null);
        MerchantCustomer c = (found != null && fId.equals(found.getFactoryId())) ? found : null;
        model.addAttribute("c", c);
        if (c != null) {
            // 只取该客户的订单（旧版列的是全厂订单，语义完全错误）
            List<MerchantSalesOrder> own = erpService.getSalesOrders(fId, null).stream()
                    .filter(so -> c.getCustomerName().equals(nvl(so.getCustomerName())))
                    .collect(Collectors.toList());
            model.addAttribute("orders", own);
            BigDecimal amount = own.stream()
                    .filter(so -> !"CANCELLED".equals(so.getStatus()))
                    .map(so -> so.getTotalAmount() != null ? so.getTotalAmount() : BigDecimal.ZERO)
                    .reduce(BigDecimal.ZERO, BigDecimal::add);
            int cancelled = (int) own.stream().filter(so -> "CANCELLED".equals(so.getStatus())).count();
            long completed = own.stream().filter(so -> "COMPLETED".equals(so.getStatus())).count();
            model.addAttribute("orderCount", own.size());
            model.addAttribute("orderAmount", "¥" + amount.setScale(2, RoundingMode.HALF_UP));
            model.addAttribute("orderAvg", "¥" + avgAmount(amount, (int) own.stream()
                    .filter(so -> !"CANCELLED".equals(so.getStatus())).count()).setScale(2, RoundingMode.HALF_UP));
            model.addAttribute("cancelledCount", cancelled);
            model.addAttribute("completedCount", completed);
            model.addAttribute("settlementLabel",
                    SETTLEMENT_LABELS.getOrDefault(nvl(c.getSettlementPeriod(), "未设置"), nvl(c.getSettlementPeriod(), "未设置")));
            model.addAttribute("statusLabel", "ACTIVE".equals(c.getStatus()) ? "合作中" : "已停用");
            // 订单状态分布
            Map<String, Integer> statusDist = new LinkedHashMap<>();
            for (MerchantSalesOrder so : own) {
                statusDist.merge(SALES_ORDER_STATUS_LABELS.getOrDefault(nvl(so.getStatus(), "QUOTING"), nvl(so.getStatus(), "报价中")),
                        1, Integer::sum);
            }
            List<CusBucket> buckets = new ArrayList<>();
            statusDist.forEach((name, v) -> buckets.add(new CusBucket(name, v)));
            model.addAttribute("orderStatusBuckets", buckets);
        }
        model.addAttribute("pageTitle", "客户详情");
        return "erp/customer-detail";
    }

    @PostMapping("/customers/update")
    public String updateCustomer(MerchantCustomer c, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (c.getId() == null) {
            ra.addFlashAttribute("error", "缺少客户 ID");
            return "redirect:/merchant/erp/customers";
        }
        MerchantCustomer existing = customerRepo.findById(c.getId()).orElse(null);
        if (existing == null || !fId.equals(existing.getFactoryId())) {
            ra.addFlashAttribute("error", "客户不存在或不属于本厂");
            return "redirect:/merchant/erp/customers";
        }
        if (c.getCustomerName() == null || c.getCustomerName().isBlank()) {
            ra.addFlashAttribute("error", "请填写客户名称");
            return "redirect:/merchant/erp/customers/" + c.getId();
        }
        existing.setCustomerName(c.getCustomerName().trim());
        existing.setContactPerson(c.getContactPerson());
        existing.setPhone(c.getPhone());
        existing.setSettlementPeriod(c.getSettlementPeriod());
        existing.setAddress(c.getAddress());
        existing.setRemark(c.getRemark());
        if (c.getStatus() != null && !c.getStatus().isBlank()) existing.setStatus(c.getStatus());
        erpService.saveCustomer(existing);
        ra.addFlashAttribute("success", "客户档案已更新");
        return "redirect:/merchant/erp/customers/" + c.getId();
    }

    // ===== BOM编辑/删除 =====
    /** 删除配方（按配方编号整体删除），校验工厂归属防跨厂越权。 */
    @PostMapping("/bom/delete/{code}")
    public String deleteBom(@PathVariable String code, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantBomItem> mine = erpService.getBoms(fId).stream()
                .filter(b -> code.equals(b.getBomCode()))
                .collect(Collectors.toList());
        if (mine.isEmpty()) {
            ra.addFlashAttribute("error", "配方不存在或不属于本厂");
            return "redirect:/merchant/erp/bom";
        }
        for (MerchantBomItem b : mine) erpService.deleteBom(b.getId());
        ra.addFlashAttribute("success", "配方「" + code + "」已删除（" + mine.size() + " 行成分）");
        return "redirect:/merchant/erp/bom";
    }

    // ===== 看板 =====
    /**
     * 车间看板：按「工序泳道 + 工位负载 + 质检 + 产出」组织，指标全部按本厂全量统计。
     * 工序数据一次性批量取，避免逐工单查询造成 N+1。
     */
    @GetMapping("/kanban")
    public String kanban(Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantWorkOrder> allOrders = erpService.getWorkOrders(fId, null);
        LocalDate today = LocalDate.now();

        Map<String, Long> statusCount = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) {
            statusCount.merge(nvl(o.getStatus(), "PENDING"), 1L, Long::sum);
        }
        long pending = statusCount.getOrDefault("PENDING", 0L);
        long released = statusCount.getOrDefault("RELEASED", 0L);
        long inProcess = statusCount.getOrDefault("IN_PROCESS", 0L);
        long completed = statusCount.getOrDefault("COMPLETED", 0L);
        long closed = statusCount.getOrDefault("CLOSED", 0L);
        long cancelled = statusCount.getOrDefault("CANCELLED", 0L);
        long active = pending + released + inProcess;

        // 批量取全部工序，按工单分组
        List<Long> orderIds = allOrders.stream().map(MerchantWorkOrder::getId).collect(Collectors.toList());
        Map<Long, List<MerchantWorkOrderProcess>> procByOrder = new LinkedHashMap<>();
        if (!orderIds.isEmpty()) {
            for (MerchantWorkOrderProcess p :
                    processRepo.findByWorkOrderIdInOrderByWorkOrderIdAscProcessSeqAsc(orderIds)) {
                procByOrder.computeIfAbsent(p.getWorkOrderId(), k -> new ArrayList<>()).add(p);
            }
        }

        // 工序泳道：按工序名分列，卡片为该工序在制的工单
        Map<String, List<KanbanCard>> laneMap = new LinkedHashMap<>();
        Map<String, Integer> laneDone = new LinkedHashMap<>();
        Map<String, String> laneOrder = new LinkedHashMap<>();   // 工序名 → 首次出现顺序
        Map<Long, MerchantWorkOrder> orderById = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) orderById.put(o.getId(), o);

        int seq = 0;
        for (MerchantWorkOrderProcess p : procByOrder.values().stream().flatMap(List::stream)
                .collect(Collectors.toList())) {
            String pname = (p.getProcessName() != null && !p.getProcessName().isBlank())
                    ? p.getProcessName() : p.getProcessType();
            laneOrder.putIfAbsent(pname, String.format("%03d", seq++));
            if ("COMPLETED".equals(p.getStatus())) {
                laneDone.merge(pname, 1, Integer::sum);
            }
            MerchantWorkOrder o = orderById.get(p.getWorkOrderId());
            if (o == null || "CANCELLED".equals(o.getStatus()) || "CLOSED".equals(o.getStatus())) continue;
            String status = "PENDING".equals(p.getStatus()) ? "WAITING"
                    : "COMPLETED".equals(p.getStatus()) ? "DONE"
                    : "OUTSOURCED".equals(p.getStatus()) ? "OUTSOURCE" : "RUNNING";
            laneMap.computeIfAbsent(pname, k -> new ArrayList<>()).add(new KanbanCard(
                    p.getId(), o.getWorkOrderNo(), o.getProductName(), o.getTotalQty(),
                    o.getCompletedQty(), o.getDefectiveQty(), p.getStatus(), p.getAssignedWorker(),
                    p.getProcessSeq(), status, o.getPriority(), o.getScheduledDate()));
        }
        List<KanbanLane> lanes = new ArrayList<>();
        laneOrder.forEach((name, ord) -> {
            List<KanbanCard> cards = laneMap.getOrDefault(name, List.of());
            cards.sort((a, b) -> {
                int s = Integer.compare(statusRank(a.status), statusRank(b.status));
                return s != 0 ? s : Integer.compare(a.processSeq, b.processSeq);
            });
            lanes.add(new KanbanLane(name, ord, cards, laneDone.getOrDefault(name, 0)));
        });
        lanes.sort((a, b) -> a.order.compareTo(b.order));

        // 工位负载：在制卡数最多的工序
        List<KanbanLoad> loads = new ArrayList<>();
        for (KanbanLane l : lanes) {
            long running = l.cards.stream().filter(c -> "RUNNING".equals(c.status)).count();
            long waiting = l.cards.stream().filter(c -> "WAITING".equals(c.status)).count();
            loads.add(new KanbanLoad(l.name, running, waiting, l.done));
        }
        loads.sort((a, b) -> Long.compare(b.running + b.waiting, a.running + a.waiting));
        long maxLoad = loads.stream().mapToLong(KanbanLoad::getTotal).max().orElse(0);

        // 质检：合格率与不良分类
        List<MerchantQualityInspection> qcs = erpService.getInspections(fId, null);
        int qcTotal = 0, qcDefect = 0, qcPassCount = 0;
        Map<String, Integer> defectCat = new LinkedHashMap<>();
        for (MerchantQualityInspection q : qcs) {
            qcTotal += q.getTotalQty();
            qcDefect += q.getDefectiveQty();
            if ("PASS".equals(q.getResult())) qcPassCount++;
            if (q.getDefectiveQty() > 0 && q.getDefectCategory() != null && !q.getDefectCategory().isBlank()) {
                defectCat.merge(q.getDefectCategory(), q.getDefectiveQty(), Integer::sum);
            }
        }
        List<KanbanDefect> defects = new ArrayList<>();
        defectCat.forEach((k, v) -> defects.add(new KanbanDefect(k, v)));
        defects.sort((a, b) -> Integer.compare(b.qty, a.qty));
        int maxDefect = defects.stream().mapToInt(KanbanDefect::getQty).max().orElse(0);

        // 今日产出：按完成日归集
        Map<LocalDate, Integer> outputByDay = new LinkedHashMap<>();
        for (MerchantWorkOrder o : allOrders) {
            if (o.getCompletedDate() != null) {
                outputByDay.merge(o.getCompletedDate(), o.getCompletedQty(), Integer::sum);
            }
        }
        List<KanbanOutput> outputs = new ArrayList<>();
        for (int i = 6; i >= 0; i--) {
            LocalDate d = today.minusDays(i);
            outputs.add(new KanbanOutput(d, outputByDay.getOrDefault(d, 0)));
        }
        int maxOutput = outputs.stream().mapToInt(KanbanOutput::getQty).max().orElse(0);

        // 计件工资：本厂累计与当月
        List<MerchantPieceRateWage> wages = erpService.getWages(fId, null);
        String curMonth = today.format(DateTimeFormatter.ofPattern("yyyyMM"));
        BigDecimal wageTotal = BigDecimal.ZERO;
        BigDecimal monthWage = BigDecimal.ZERO;
        for (MerchantPieceRateWage w : wages) {
            if (w.getTotalWage() != null) {
                wageTotal = wageTotal.add(w.getTotalWage());
                if (curMonth.equals(w.getMonth())) monthWage = monthWage.add(w.getTotalWage());
            }
        }

        // 交期异常：未完结且逾期或紧急
        List<MerchantWorkOrder> alerts = allOrders.stream()
                .filter(o -> !"COMPLETED".equals(o.getStatus()) && !"CLOSED".equals(o.getStatus())
                        && !"CANCELLED".equals(o.getStatus()))
                .filter(o -> "URGENT".equals(o.getPriority())
                        || (o.getScheduledDate() != null && o.getScheduledDate().isBefore(today)))
                .collect(Collectors.toList());
        if (alerts.size() > 8) alerts = alerts.subList(0, 8);

        // 低库存：口径与物料库存页一致（minStock>0 且 currentStock<=minStock）
        List<MerchantMaterial> mats = erpService.getMaterials(fId, null);
        List<MerchantMaterial> lowStock = mats.stream()
                .filter(m -> m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock())
                .collect(Collectors.toList());

        model.addAttribute("lanes", lanes);
        model.addAttribute("loads", loads);
        model.addAttribute("maxLoad", maxLoad);
        model.addAttribute("defects", defects);
        model.addAttribute("maxDefect", maxDefect);
        model.addAttribute("outputs", outputs);
        model.addAttribute("maxOutput", maxOutput);
        model.addAttribute("alerts", alerts);
        model.addAttribute("lowStock", lowStock);
        model.addAttribute("qcTotal", qcTotal);
        model.addAttribute("qcDefect", qcDefect);
        model.addAttribute("qcPass", qcPassCount);
        // 合格率口径：合格件数 / 检验件数（此前误用「合格单数 ÷ 检验件数」，单位错配）
        model.addAttribute("qcRate", qcTotal > 0
                ? String.format("%.1f%%", Math.max(0, qcTotal - qcDefect) * 100.0 / qcTotal) : "—");
        model.addAttribute("wageTotal", "¥" + wageTotal.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("monthWage", "¥" + monthWage.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("curMonth", curMonth);
        model.addAttribute("today", today);
        model.addAttribute("totalOrders", allOrders.size());
        model.addAttribute("activeCount", active);
        model.addAttribute("cancelledCount", cancelled);
        model.addAttribute("denom", Math.max(1, allOrders.size()));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("工单总数", allOrders.size()),
                ListStats.stat("在制工单", active, "warn"),
                ListStats.stat("生产中", inProcess, "accent"),
                ListStats.stat("已完成", completed + closed, "ok"),
                ListStats.stat("待排产", pending + released, "warn"),
                ListStats.stat("不良品", allOrders.stream().mapToInt(MerchantWorkOrder::getDefectiveQty).sum(), "danger")
        ));
        model.addAttribute("pageTitle", "车间看板");
        return "erp/kanban";
    }

    private static int statusRank(String status) {
        return "RUNNING".equals(status) ? 0 : "WAITING".equals(status) ? 1
                : "OUTSOURCE".equals(status) ? 2 : 3;
    }

    /** 看板工序泳道。 */
    public static class KanbanLane {
        private final String name;
        private final String order;
        private final List<KanbanCard> cards;
        private final int done;
        public KanbanLane(String name, String order, List<KanbanCard> cards, int done) {
            this.name = name; this.order = order; this.cards = cards; this.done = done;
        }
        public String getName() { return name; }
        public String getOrder() { return order; }
        public List<KanbanCard> getCards() { return cards; }
        public int getDone() { return done; }
        public long getRunning() { return cards.stream().filter(c -> "RUNNING".equals(c.status)).count(); }
        public long getWaiting() { return cards.stream().filter(c -> "WAITING".equals(c.status)).count(); }
    }

    /** 看板上的一张工序卡片。 */
    public static class KanbanCard {
        private final Long processId;
        private final String orderNo;
        private final String productName;
        private final int totalQty;
        private final int completedQty;
        private final int defectiveQty;
        private final String processStatus;
        private final String worker;
        private final int processSeq;
        private final String status;
        private final String priority;
        private final LocalDate scheduledDate;
        public KanbanCard(Long processId, String orderNo, String productName, int totalQty, int completedQty,
                          int defectiveQty, String processStatus, String worker, int processSeq,
                          String status, String priority, LocalDate scheduledDate) {
            this.processId = processId; this.orderNo = orderNo; this.productName = productName;
            this.totalQty = totalQty; this.completedQty = completedQty; this.defectiveQty = defectiveQty;
            this.processStatus = processStatus; this.worker = worker; this.processSeq = processSeq;
            this.status = status; this.priority = priority; this.scheduledDate = scheduledDate;
        }
        public Long getProcessId() { return processId; }
        public String getOrderNo() { return orderNo; }
        public String getProductName() { return productName; }
        public int getTotalQty() { return totalQty; }
        public int getCompletedQty() { return completedQty; }
        public int getDefectiveQty() { return defectiveQty; }
        public String getProcessStatus() { return processStatus; }
        public String getWorker() { return worker; }
        public int getProcessSeq() { return processSeq; }
        public String getStatus() { return status; }
        public String getPriority() { return priority; }
        public LocalDate getScheduledDate() { return scheduledDate; }
        public boolean isOverdue() {
            return scheduledDate != null && scheduledDate.isBefore(LocalDate.now());
        }
    }

    /** 工序负载排行。 */
    public static class KanbanLoad {
        private final String name;
        private final long running;
        private final long waiting;
        private final int done;
        public KanbanLoad(String name, long running, long waiting, int done) {
            this.name = name; this.running = running; this.waiting = waiting; this.done = done;
        }
        public String getName() { return name; }
        public long getRunning() { return running; }
        public long getWaiting() { return waiting; }
        public int getDone() { return done; }
        public long getTotal() { return running + waiting; }
    }

    /** 不良分类统计。 */
    public static class KanbanDefect {
        private final String category;
        private final int qty;
        public KanbanDefect(String category, int qty) { this.category = category; this.qty = qty; }
        public String getCategory() { return category; }
        public int getQty() { return qty; }
    }

    /** 每日产出。 */
    public static class KanbanOutput {
        private final LocalDate date;
        private final int qty;
        public KanbanOutput(LocalDate date, int qty) { this.date = date; this.qty = qty; }
        public LocalDate getDate() { return date; }
        public int getQty() { return qty; }
        public String getLabel() { return date.format(DateTimeFormatter.ofPattern("MM-dd")); }
    }

    /** 质检三阶段（首检 / 巡检 / 成品检）。 */
    public static class QcStage {
        private final String code;
        private final String label;
        private final int inspected;
        private final int defective;
        private final String rate;
        public QcStage(String code, String label, int inspected, int defective, String rate) {
            this.code = code; this.label = label; this.inspected = inspected;
            this.defective = defective; this.rate = rate;
        }
        public String getCode() { return code; }
        public String getLabel() { return label; }
        public int getInspected() { return inspected; }
        public int getDefective() { return defective; }
        public String getRate() { return rate; }
    }

    /** 不良分类统计。 */
    public static class QcDefect {
        private final String label;
        private final int qty;
        public QcDefect(String label, int qty) { this.label = label; this.qty = qty; }
        public String getLabel() { return label; }
        public int getQty() { return qty; }
    }

    /** 检验员绩效。 */
    public static class QcInspector {
        private final String name;
        private final int inspected;
        private final int defective;
        private final int count;
        private final String rate;
        public QcInspector(String name, int inspected, int defective, int count, String rate) {
            this.name = name; this.inspected = inspected; this.defective = defective;
            this.count = count; this.rate = rate;
        }
        public String getName() { return name; }
        public int getInspected() { return inspected; }
        public int getDefective() { return defective; }
        public int getCount() { return count; }
        public String getRate() { return rate; }
        /** 合格率数值（用于排序）。 */
        public double rateValue() {
            if (inspected <= 0) return 0d;
            return (inspected - defective) * 100.0 / inspected;
        }
    }

    /** 工单质量排名。 */
    public static class QcOrderRank {
        private final Long orderId;
        private final String orderNo;
        private final String productName;
        private final int inspected;
        private final int defective;
        private final String rate;
        public QcOrderRank(Long orderId, String orderNo, String productName,
                           int inspected, int defective, String rate) {
            this.orderId = orderId; this.orderNo = orderNo; this.productName = productName;
            this.inspected = inspected; this.defective = defective; this.rate = rate;
        }
        public Long getOrderId() { return orderId; }
        public String getOrderNo() { return orderNo; }
        public String getProductName() { return productName; }
        public int getInspected() { return inspected; }
        public int getDefective() { return defective; }
        public String getRate() { return rate; }
        /** 不良率数值（用于排序，越高越靠前）。 */
        public double rateValue() {
            if (inspected <= 0) return 0d;
            return defective * 100.0 / inspected;
        }
    }

    /** 客户档案行：真实订单数与交易额从销售单归集，中文标签服务端算好。 */
    public static class CusRow {
        private final MerchantCustomer customer;
        private final int realOrders;
        private final int cancelled;
        private final BigDecimal amount;
        private final BigDecimal avg;
        private final String settlementLabel;
        private final String tier;
        private final String tierLabel;
        private final String statusLabel;
        public CusRow(MerchantCustomer customer, int realOrders, int cancelled, BigDecimal amount,
                      BigDecimal avg, String settlementLabel, String tier, String tierLabel, String statusLabel) {
            this.customer = customer; this.realOrders = realOrders; this.cancelled = cancelled;
            this.amount = amount; this.avg = avg; this.settlementLabel = settlementLabel;
            this.tier = tier; this.tierLabel = tierLabel; this.statusLabel = statusLabel;
        }
        public MerchantCustomer getCustomer() { return customer; }
        public int getRealOrders() { return realOrders; }
        public int getCancelled() { return cancelled; }
        public BigDecimal getAmount() { return amount; }
        public BigDecimal getAvg() { return avg; }
        public String getSettlementLabel() { return settlementLabel; }
        public String getTier() { return tier; }
        public String getTierLabel() { return tierLabel; }
        public String getStatusLabel() { return statusLabel; }
        public Long getId() { return customer.getId(); }
        public String getCustomerName() { return customer.getCustomerName(); }
        public String getContactPerson() { return customer.getContactPerson(); }
        public String getPhone() { return customer.getPhone(); }
        public String getAddress() { return customer.getAddress(); }
        public String getRemark() { return customer.getRemark(); }
    }

    /** 计件工资行：状态中文标签服务端算好。 */
    public static class WageRow {
        private final MerchantPieceRateWage wage;
        private final String statusLabel;
        private final String statusTone;
        public WageRow(MerchantPieceRateWage wage, String statusLabel, String statusTone) {
            this.wage = wage; this.statusLabel = statusLabel; this.statusTone = statusTone;
        }
        public MerchantPieceRateWage getWage() { return wage; }
        public String getStatusLabel() { return statusLabel; }
        public String getStatusTone() { return statusTone; }
        public Long getId() { return wage.getId(); }
        public String getWorkerName() { return wage.getWorkerName(); }
        public String getProcessName() { return wage.getProcessName(); }
        public String getProcessType() { return wage.getProcessType(); }
        public int getTotalQty() { return wage.getTotalQty(); }
        public BigDecimal getUnitPrice() { return wage.getUnitPrice(); }
        public BigDecimal getTotalWage() { return wage.getTotalWage(); }
        public String getMonth() { return wage.getMonth(); }
        public String getRemark() { return wage.getRemark(); }
    }

    /** 工人维度汇总。 */
    public static class WageWorker {
        private final String name;
        private final BigDecimal amount;
        private final int qty;
        private final int lines;
        private final BigDecimal avg;
        public WageWorker(String name, BigDecimal amount, int qty, int lines, BigDecimal avg) {
            this.name = name; this.amount = amount; this.qty = qty; this.lines = lines; this.avg = avg;
        }
        public String getName() { return name; }
        public BigDecimal getAmount() { return amount; }
        public int getQty() { return qty; }
        public int getLines() { return lines; }
        public BigDecimal getAvg() { return avg; }
    }

    /** 经营分析月度趋势行：百分比服务端算好，模板不做算术。 */
    public static class AnTrend {
        private final String label;
        private final long orders;
        private final long qty;
        private int ordersPct;
        private int qtyPct;
        public AnTrend(String label, long orders, long qty) {
            this.label = label; this.orders = orders; this.qty = qty;
        }
        public String getLabel() { return label; }
        public long getOrders() { return orders; }
        public long getQty() { return qty; }
        public int getOrdersPct() { return ordersPct; }
        public int getQtyPct() { return qtyPct; }
        public void setOrdersPct(int ordersPct) { this.ordersPct = ordersPct; }
        public void setQtyPct(int qtyPct) { this.qtyPct = qtyPct; }
    }

    /** 经营分析条形分布行：中文名、显示值、占比。 */
    public static class AnBar {
        private final String name;
        private final String value;
        private final int pct;
        public AnBar(String name, String value, int pct) {
            this.name = name; this.value = value; this.pct = pct;
        }
        public String getName() { return name; }
        public String getValue() { return value; }
        public int getPct() { return pct; }
    }

    /** 按工人分组的计件台账，展开后是工序明细行。 */
    public static class WageGroup {
        private final String name;
        private final BigDecimal amount;
        private final int qty;
        private final List<WageRow> rows;
        public WageGroup(String name, BigDecimal amount, int qty, List<WageRow> rows) {
            this.name = name; this.amount = amount; this.qty = qty; this.rows = rows;
        }
        public String getName() { return name; }
        public BigDecimal getAmount() { return amount; }
        public int getQty() { return qty; }
        public List<WageRow> getRows() { return rows; }
    }

    /** 工序维度金额分布。 */
    public static class WageBucket {
        private final String name;
        private final BigDecimal amount;
        private final int percent;
        public WageBucket(String name, BigDecimal amount, int percent) {
            this.name = name; this.amount = amount; this.percent = percent;
        }
        public String getName() { return name; }
        public BigDecimal getAmount() { return amount; }
        public int getPercent() { return percent; }
    }

    /** 客户维度分组计数（账期 / 订单状态分布）。 */
    public static class CusBucket {
        private final String name;
        private final long count;
        public CusBucket(String name, long count) { this.name = name; this.count = count; }
        public String getName() { return name; }
        public long getCount() { return count; }
    }

    /** 客户交易排行。 */
    public static class CusRank {
        private final Long customerId;
        private final String customerName;
        private final int orders;
        private final BigDecimal amount;
        public CusRank(Long customerId, String customerName, int orders, BigDecimal amount) {
            this.customerId = customerId; this.customerName = customerName;
            this.orders = orders; this.amount = amount;
        }
        public Long getCustomerId() { return customerId; }
        public String getCustomerName() { return customerName; }
        public int getOrders() { return orders; }
        public BigDecimal getAmount() { return amount; }
    }

    /** 质检记录行：工单号与中文标签都在服务端算好。 */
    public static class QcRow {
        private final MerchantQualityInspection qc;        private final String orderNo;
        private final String productName;
        private final String typeLabel;
        private final String resultLabel;
        private final String defectLabel;
        public QcRow(MerchantQualityInspection qc, String orderNo, String productName,
                     String typeLabel, String resultLabel, String defectLabel) {
            this.qc = qc; this.orderNo = orderNo; this.productName = productName;
            this.typeLabel = typeLabel; this.resultLabel = resultLabel; this.defectLabel = defectLabel;
        }
        public MerchantQualityInspection getQc() { return qc; }
        public String getOrderNo() { return orderNo; }
        public String getProductName() { return productName; }
        public String getTypeLabel() { return typeLabel; }
        public String getResultLabel() { return resultLabel; }
        public String getDefectLabel() { return defectLabel; }
        public Long getId() { return qc.getId(); }
        public String getInspectionNo() { return qc.getInspectionNo(); }
        public int getTotalQty() { return qc.getTotalQty(); }
        public int getDefectiveQty() { return qc.getDefectiveQty(); }
        public String getInspector() { return qc.getInspector(); }
        public String getMaterialBatchNo() { return qc.getMaterialBatchNo(); }
        public String getDefectDescription() { return qc.getDefectDescription(); }
        public String getRemark() { return qc.getRemark(); }
        public LocalDateTime getInspectionDate() { return qc.getInspectionDate(); }
        public LocalDateTime getCreatedAt() { return qc.getCreatedAt(); }
        /** 不良率（带 % 号）。 */
        public String getRate() {
            int t = qc.getTotalQty();
            return t > 0 ? String.format("%.2f%%", qc.getDefectiveQty() * 100.0 / t) : "0%";
        }
    }

    // ===== 财务 =====
    @GetMapping("/finance")
    public String finance(Model model) {
        Map<String, Object> summary = erpService.getFinanceSummary(MerchantSessionUtils.currentFactoryId());
        model.addAttribute("summary", summary);
        // 指标卡统计口径：全厂财务汇总（全量数据）
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("库存价值", "¥" + summary.get("totalInventoryValue"), "ok"),
                ListStats.stat("物料种类", summary.get("totalMaterials")),
                ListStats.stat("应收金额", "¥" + summary.get("totalReceivable"), "accent"),
                ListStats.stat("应收笔数", summary.get("receivableCount")),
                ListStats.stat("应付金额(估)", "¥" + summary.get("totalPayable"), "warn"),
                ListStats.stat("工资总额", "¥" + summary.get("totalWages"), "warn"),
                ListStats.stat("工单总数", summary.get("totalOrders"))
        ));
        model.addAttribute("pageTitle", "财务核算");
        return "erp/finance";
    }

    // ===== 销售订单 =====
    @GetMapping("/orders")
    public String salesOrders(String status, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantSalesOrder> all = erpService.getSalesOrders(fId, null);
        model.addAttribute("orders", erpService.getSalesOrders(fId, status));
        model.addAttribute("status", status);
        // 指标卡统计口径：全厂销售订单全量（不受状态筛选影响）
        long quotingCount = all.stream().filter(o -> "QUOTING".equals(o.getStatus())).count();
        long producingCount = all.stream().filter(o -> "IN_PRODUCTION".equals(o.getStatus())).count();
        long completedCount = all.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count();
        long cancelledCount = all.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("订单总数", all.size()),
                ListStats.stat("报价中", quotingCount, "warn"),
                ListStats.stat("生产中", producingCount, "accent"),
                ListStats.stat("已完成", completedCount, "ok"),
                ListStats.stat("已取消", cancelledCount, "danger")
        ));
        model.addAttribute("pageTitle", "销售订单");
        return "erp/orders";
    }

    @PostMapping("/orders/create")
    public String createSalesOrder(MerchantSalesOrder so, RedirectAttributes ra) {
        so.setFactoryId(MerchantSessionUtils.currentFactoryId());
        erpService.createSalesOrder(so);
        ra.addFlashAttribute("success", "订单创建成功，等待报价");
        return "redirect:/merchant/erp/orders";
    }

    @PostMapping("/orders/review")
    public String reviewOrder(Long orderId, Boolean approved, String reviewComment, RedirectAttributes ra) {
        String reviewer = "管理员";
        erpService.reviewOrder(orderId, approved != null && approved, reviewer, reviewComment);
        ra.addFlashAttribute("success", "订单审核完成");
        return "redirect:/merchant/erp/orders";
    }

    @PostMapping("/orders/ship")
    public String shipOrder(Long orderId, int qty, RedirectAttributes ra) {
        erpService.shipOrder(orderId, qty);
        ra.addFlashAttribute("success", "发货成功");
        return "redirect:/merchant/erp/orders";
    }

    // ===== 批次追溯 =====
    @GetMapping("/trace")
    public String trace(@RequestParam(required = false) String batchNo, Model model) {
        if (batchNo != null && !batchNo.isBlank()) {
            model.addAttribute("trace", erpService.traceByBatch(batchNo));
        }
        model.addAttribute("batchNos", erpService.getBatchNos(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("batchNo", batchNo);
        model.addAttribute("pageTitle", "批次追溯");
        return "erp/trace";
    }

    // ===== 呆滞物料 =====
    @GetMapping("/stagnant")
    public String stagnant(@RequestParam(defaultValue = "30") int days, Model model) {
        List<Map<String, Object>> items = erpService.getStagnantMaterials(MerchantSessionUtils.currentFactoryId(), days);
        model.addAttribute("items", items);
        model.addAttribute("days", days);
        // 指标卡统计口径：当前呆滞阈值下的全量呆滞物料（非分页/非当前页）
        BigDecimal totalValue = items.stream()
                .map(i -> i.get("stockValue") instanceof BigDecimal b ? b : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<Long> dormantDays = items.stream()
                .map(i -> i.get("dormantDays") instanceof Number n ? n.longValue() : 0L)
                .toList();
        long maxDays = dormantDays.stream().mapToLong(Long::longValue).max().orElse(0L);
        long avgDays = Math.round(dormantDays.stream().mapToLong(Long::longValue).average().orElse(0));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("呆滞物料", items.size(), "warn"),
                ListStats.stat("呆滞金额", "¥" + totalValue, "accent"),
                ListStats.stat("最长呆滞", maxDays + " 天", "danger"),
                ListStats.stat("平均呆滞", avgDays + " 天")
        ));
        model.addAttribute("pageTitle", "呆滞物料");
        return "erp/stagnant";
    }

    // ===== 外协管理 =====
    @GetMapping("/outsource")
    public String outsourceList(Model model) {
        List<MerchantWorkOrderProcess> processes = erpService.getOutsourceProcesses(MerchantSessionUtils.currentFactoryId());
        model.addAttribute("processes", processes);
        model.addAttribute("orders", erpService.getWorkOrders(MerchantSessionUtils.currentFactoryId(), null));
        model.addAttribute("processableProcesses", erpService.getProcessableProcesses(MerchantSessionUtils.currentFactoryId()));
        // 指标卡统计口径：全厂外协工序全量
        long outsourcedCount = processes.stream().filter(p -> "OUTSOURCED".equals(p.getStatus())).count();
        long returnedCount = processes.stream().filter(p -> "COMPLETED".equals(p.getStatus())).count();
        BigDecimal totalCost = processes.stream()
                .map(p -> p.getOutsourceCost() != null ? p.getOutsourceCost() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("外协工序总数", processes.size()),
                ListStats.stat("外协中", outsourcedCount, "warn"),
                ListStats.stat("已回厂", returnedCount, "ok"),
                ListStats.stat("外协费用合计", "¥" + totalCost, "accent")
        ));
        model.addAttribute("pageTitle", "外协管理");
        return "erp/outsource";
    }

    @PostMapping("/outsource/set")
    public String setOutsource(Long processId, String outsourcedTo, java.math.BigDecimal cost, RedirectAttributes ra) {
        erpService.setOutsource(processId, outsourcedTo, cost);
        ra.addFlashAttribute("success", "已设为外协");
        return "redirect:/merchant/erp/outsource";
    }

    @PostMapping("/outsource/complete")
    public String completeOutsource(Long processId, int qty, RedirectAttributes ra) {
        erpService.completeOutsource(processId, qty);
        ra.addFlashAttribute("success", "外协完工回厂");
        return "redirect:/merchant/erp/outsource";
    }

    // ===== 客户档案 =====
    /** 结算账期中文名。 */
    private static final Map<String, String> SETTLEMENT_LABELS = new LinkedHashMap<>();
    static {
        SETTLEMENT_LABELS.put("月结30天", "月结 30 天");
        SETTLEMENT_LABELS.put("现结", "现结");
        SETTLEMENT_LABELS.put("货到付款", "货到付款");
    }

    /** 销售订单状态中文名。 */
    private static final Map<String, String> SALES_ORDER_STATUS_LABELS = new LinkedHashMap<>();
    static {
        SALES_ORDER_STATUS_LABELS.put("QUOTING", "报价中");
        SALES_ORDER_STATUS_LABELS.put("REVIEW", "待审核");
        SALES_ORDER_STATUS_LABELS.put("APPROVED", "已通过");
        SALES_ORDER_STATUS_LABELS.put("IN_PRODUCTION", "生产中");
        SALES_ORDER_STATUS_LABELS.put("SHIPPED", "已发货");
        SALES_ORDER_STATUS_LABELS.put("COMPLETED", "已完成");
        SALES_ORDER_STATUS_LABELS.put("CANCELLED", "已取消");
    }

    /**
     * 客户档案看板：客户分层、账期分布、客户排行均按本厂全量统计。
     * 累计订单数与累计交易额从销售单按客户名真实归集（实体上的 totalOrders/totalAmount
     * 此前无任何维护逻辑，永远是 0，属死字段）。
     */
    @GetMapping("/customers")
    public String customers(String status, String settlement, String q, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantCustomer> all = erpService.getCustomers(fId);
        List<MerchantSalesOrder> orders = erpService.getSalesOrders(fId, null);

        // 按客户名归集真实订单与金额
        Map<String, long[]> orderAgg = new LinkedHashMap<>();   // [订单数, 取消数]
        Map<String, BigDecimal> amountAgg = new LinkedHashMap<>();
        Map<String, List<MerchantSalesOrder>> ordersByCustomer = new LinkedHashMap<>();
        for (MerchantSalesOrder so : orders) {
            String name = nvl(so.getCustomerName());
            if (name.isEmpty()) continue;
            long[] a = orderAgg.computeIfAbsent(name, k -> new long[2]);
            a[0]++;
            if ("CANCELLED".equals(so.getStatus())) a[1]++;
            BigDecimal amt = so.getTotalAmount() != null ? so.getTotalAmount() : BigDecimal.ZERO;
            amountAgg.merge(name, amt, BigDecimal::add);
            ordersByCustomer.computeIfAbsent(name, k -> new ArrayList<>()).add(so);
        }
        // 客户名 → 客户档案，便于把订单挂到具体客户上
        Map<String, MerchantCustomer> customerByName = new LinkedHashMap<>();
        for (MerchantCustomer c : all) customerByName.put(c.getCustomerName(), c);

        BigDecimal totalAmount = BigDecimal.ZERO;
        int totalOrders = 0;
        Map<String, Long> periodAgg = new LinkedHashMap<>();
        List<CusRow> rows = new ArrayList<>();
        String kw = q == null ? "" : q.trim().toLowerCase();
        for (MerchantCustomer c : all) {
            long[] a = orderAgg.getOrDefault(c.getCustomerName(), new long[2]);
            BigDecimal amt = amountAgg.getOrDefault(c.getCustomerName(), BigDecimal.ZERO);
            int realOrders = (int) a[0];
            int cancelled = (int) a[1];
            totalOrders += realOrders;
            totalAmount = totalAmount.add(amt);
            String period = c.getSettlementPeriod() == null || c.getSettlementPeriod().isBlank()
                    ? "未设置" : c.getSettlementPeriod();
            periodAgg.merge(period, 1L, Long::sum);
            // 分层：有交易且金额 >= 均值 → 核心客户；有交易 → 活跃；无交易 → 潜在
            String tier = realOrders == 0 ? "POTENTIAL" : (amt.compareTo(threshold(totalAmount, totalOrders, all.size())) >= 0 ? "CORE" : "ACTIVE");
            String tierLabel = "POTENTIAL".equals(tier) ? "潜在客户" : "CORE".equals(tier) ? "核心客户" : "活跃客户";
            if (status != null && !status.isBlank() && !status.equals(c.getStatus())) continue;
            if (settlement != null && !settlement.isBlank() && !settlement.equals(period)) continue;
            if (!kw.isEmpty()) {
                String hay = String.join(" ", nvl(c.getCustomerName()), nvl(c.getContactPerson()),
                        nvl(c.getPhone()), nvl(c.getAddress()), nvl(c.getRemark()));
                if (!hay.toLowerCase().contains(kw)) continue;
            }
            rows.add(new CusRow(c, realOrders, cancelled, amt,
                    avgAmount(amt, realOrders),
                    SETTLEMENT_LABELS.getOrDefault(period, period),
                    tier, tierLabel,
                    "ACTIVE".equals(c.getStatus()) ? "合作中" : "已停用"));
        }
        rows.sort((a, b) -> b.amount.compareTo(a.amount));

        List<CusBucket> periodBuckets = new ArrayList<>();
        periodAgg.forEach((name, v) -> periodBuckets.add(new CusBucket(
                SETTLEMENT_LABELS.getOrDefault(name, name), v)));
        periodBuckets.sort((a, b) -> Long.compare(b.count, a.count));

        List<CusRank> ranks = new ArrayList<>();
        for (CusRow r : rows) {
            ranks.add(new CusRank(r.getCustomer().getId(), r.getCustomer().getCustomerName(),
                    r.getRealOrders(), r.getAmount()));
        }
        if (ranks.size() > 8) ranks = new ArrayList<>(ranks.subList(0, 8));

        long activeCount = all.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        long noOrderCount = rows.stream().filter(r -> r.getRealOrders() == 0).count();

        model.addAttribute("rows", rows);
        model.addAttribute("customers", rows);
        model.addAttribute("periodBuckets", periodBuckets);
        model.addAttribute("ranks", ranks);
        model.addAttribute("status", status);
        model.addAttribute("settlement", settlement);
        model.addAttribute("q", q);
        model.addAttribute("totalOrders", totalOrders);
        model.addAttribute("totalAmount", "¥" + totalAmount.setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("noOrderCount", noOrderCount);
        model.addAttribute("avgAmount", "¥" + avgAmount(totalAmount, totalOrders).setScale(2, RoundingMode.HALF_UP));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("客户总数", all.size()),
                ListStats.stat("合作中", activeCount, "ok"),
                ListStats.stat("已停用", all.size() - activeCount, "warn"),
                ListStats.stat("真实订单", totalOrders, "accent"),
                ListStats.stat("交易总额", "¥" + totalAmount.setScale(2, RoundingMode.HALF_UP), "accent"),
                ListStats.stat("零交易客户", noOrderCount, "danger")
        ));
        model.addAttribute("pageTitle", "客户档案");
        return "erp/customers";
    }

    /** 客户客单价。 */
    private static BigDecimal avgAmount(BigDecimal amount, int orders) {
        if (orders <= 0) return BigDecimal.ZERO;
        return amount.divide(BigDecimal.valueOf(orders), 2, RoundingMode.HALF_UP);
    }

    /** 核心客户阈值：单客户累计金额 ≥ 全厂平均客单价。 */
    private static BigDecimal threshold(BigDecimal totalAmount, int totalOrders, int customerCount) {
        if (customerCount <= 0 || totalOrders <= 0) return BigDecimal.ZERO;
        return totalAmount.divide(BigDecimal.valueOf(customerCount), 2, RoundingMode.HALF_UP);
    }

    @PostMapping("/customers/save")
    public String saveCustomer(MerchantCustomer c, RedirectAttributes ra) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        if (c.getCustomerName() == null || c.getCustomerName().isBlank()) {
            ra.addFlashAttribute("error", "请填写客户名称");
            return "redirect:/merchant/erp/customers";
        }
        // 同名客户不允许重复建档
        boolean dup = erpService.getCustomers(fId).stream()
                .anyMatch(x -> c.getCustomerName().trim().equals(x.getCustomerName()));
        if (dup) {
            ra.addFlashAttribute("error", "客户「" + c.getCustomerName().trim() + "」已存在，请直接编辑其档案");
            return "redirect:/merchant/erp/customers";
        }
        c.setFactoryId(fId);
        c.setCustomerName(c.getCustomerName().trim());
        if (c.getSettlementPeriod() == null || c.getSettlementPeriod().isBlank()) c.setSettlementPeriod("月结30天");
        if (c.getStatus() == null || c.getStatus().isBlank()) c.setStatus("ACTIVE");
        erpService.saveCustomer(c);
        ra.addFlashAttribute("success", "客户「" + c.getCustomerName() + "」已建档");
        return "redirect:/merchant/erp/customers";
    }

    // ===== 返修单 =====
    @PostMapping("/repair/create")
    public String createRepair(Long factoryId, String customerName, String productName,
                               int qty, String defectDesc, Long originalOrderId, RedirectAttributes ra) {
        var so = erpService.createRepairOrder(
                MerchantSessionUtils.currentFactoryId(), customerName, productName, qty, defectDesc, originalOrderId);
        ra.addFlashAttribute("success", "返修单已创建，工单号: " + so.getWorkOrderNo());
        return "redirect:/merchant/erp/orders?status=IN_PRODUCTION";
    }

    // ===== 月度盘点 =====
    @GetMapping("/stocktake")
    public String stocktake(Model model) {
        model.addAttribute("items", erpService.prepareStocktake(MerchantSessionUtils.currentFactoryId()));
        model.addAttribute("pageTitle", "月度盘点");
        return "erp/stocktake";
    }

    @PostMapping("/stocktake/submit")
    public String submitStocktake(@RequestParam String stocktakeJson, RedirectAttributes ra) {
        // Parse simple format: materialId:actualQty,...
        int count = 0;
        for (String pair : stocktakeJson.split(",")) {
            String[] parts = pair.split(":");
            if (parts.length == 2) {
                try {
                    Long mid = Long.parseLong(parts[0]);
                    int qty = Integer.parseInt(parts[1]);
                    int currentStock = materialRepo.findById(mid).map(m -> m.getCurrentStock()).orElse(0);
                    erpService.recordTransaction(MerchantSessionUtils.currentFactoryId(), mid,
                            "STOCKTAKE", qty - currentStock, "盘点", "管理员", "月度盘点");
                    count++;
                } catch (Exception ignored) {}
            }
        }
        ra.addFlashAttribute("success", "盘点完成，已更新 " + count + " 项");
        return "redirect:/merchant/erp/stocktake";
    }

    // ===== 数据分析报表 =====
    /** 工单状态中文映射（与工单管理页 stageDefs 同源）。 */
    private static final Map<String, String> WO_STATUS_LABELS = new LinkedHashMap<>();
    static {
        WO_STATUS_LABELS.put("PENDING", "待排产");
        WO_STATUS_LABELS.put("RELEASED", "已下达");
        WO_STATUS_LABELS.put("IN_PROCESS", "生产中");
        WO_STATUS_LABELS.put("COMPLETED", "已完成");
        WO_STATUS_LABELS.put("CLOSED", "已关闭");
        WO_STATUS_LABELS.put("CANCELLED", "已取消");
    }

    /**
     * 经营分析：所有数据从 ERP 事实表实时归集，口径与质检页/物料库存页/客户档案页同源。
     * 12 个月趋势的百分比在服务端算好 —— 模板禁止使用 Thymeleaf 不存在的 #numbers.maxValue。
     */
    @GetMapping("/analytics")
    public String analytics(Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantWorkOrder> wos = erpService.getWorkOrders(fId, null);
        List<MerchantQualityInspection> qcs = erpService.getInspections(fId, null);
        List<MerchantMaterial> mats = erpService.getMaterials(fId, null);
        List<MerchantSalesOrder> sos = erpService.getSalesOrders(fId, null);
        List<MerchantPieceRateWage> wages = erpService.getWages(fId, null);

        // 近 12 个月趋势：工单数 + 完工件数
        YearMonth now = YearMonth.now();
        List<AnTrend> trend = new ArrayList<>();
        for (int i = 11; i >= 0; i--) {
            YearMonth ym = now.minusMonths(i);
            long orders = 0, qty = 0;
            for (MerchantWorkOrder w : wos) {
                if (w.getCreatedAt() == null || !YearMonth.from(w.getCreatedAt()).equals(ym)) continue;
                orders++;
                qty += Math.max(0, w.getCompletedQty());
            }
            trend.add(new AnTrend(ym.toString(), orders, qty));
        }
        long maxOrders = trend.stream().mapToLong(AnTrend::getOrders).max().orElse(0);
        long maxQty = trend.stream().mapToLong(AnTrend::getQty).max().orElse(0);
        for (AnTrend t : trend) {
            t.setOrdersPct(maxOrders > 0 ? (int) Math.round(t.getOrders() * 100.0 / maxOrders) : 0);
            t.setQtyPct(maxQty > 0 ? (int) Math.round(t.getQty() * 100.0 / maxQty) : 0);
        }
        AnTrend peak = maxOrders > 0
                ? trend.stream().filter(t -> t.getOrders() > 0).max(Comparator.comparingLong(AnTrend::getOrders)).orElse(null)
                : null;

        // 质量：合格率 = (检验件数 - 不良件数) / 检验件数，与质检页完全同源
        long inspected = qcs.stream().mapToLong(q -> Math.max(0, q.getTotalQty())).sum();
        long defective = qcs.stream().mapToLong(q -> Math.max(0, q.getDefectiveQty())).sum();
        long good = Math.max(0, inspected - defective);
        String passRate = inspected > 0 ? String.format("%.2f%%", good * 100.0 / inspected) : "—";
        String defectRate = inspected > 0 ? String.format("%.2f%%", defective * 100.0 / inspected) : "—";
        Map<String, BigDecimal> defectAgg = new LinkedHashMap<>();
        for (MerchantQualityInspection q : qcs) {
            if (q.getDefectCategory() == null || q.getDefectiveQty() <= 0) continue;
            String label = QC_DEFECT_LABELS.getOrDefault(q.getDefectCategory(), q.getDefectCategory());
            defectAgg.merge(label, BigDecimal.valueOf(q.getDefectiveQty()), BigDecimal::add);
        }
        List<AnBar> defectBars = barsOf(defectAgg, false);

        // 库存价值与分类分布（中文分类，口径与物料库存页同源）
        BigDecimal invTotal = BigDecimal.ZERO;
        Map<String, BigDecimal> catAgg = new LinkedHashMap<>();
        Map<String, BigDecimal> matValueAgg = new LinkedHashMap<>();
        for (MerchantMaterial m : mats) {
            BigDecimal val = m.getPurchasePrice() != null
                    ? m.getPurchasePrice().multiply(BigDecimal.valueOf(Math.max(0, m.getCurrentStock())))
                    : BigDecimal.ZERO;
            String label = MATERIAL_CATEGORY_LABELS.getOrDefault(nvl(m.getCategory()), "未分类");
            catAgg.merge(label, val, BigDecimal::add);
            matValueAgg.merge(nvl(m.getMaterialName(), "未命名物料"), val, BigDecimal::add);
            invTotal = invTotal.add(val);
        }
        long lowStockCount = mats.stream().filter(m -> m.getMinStock() > 0 && m.getCurrentStock() <= m.getMinStock()).count();

        // 工单状态分布（中文）
        Map<String, BigDecimal> statusAgg = new LinkedHashMap<>();
        for (MerchantWorkOrder w : wos) {
            String label = WO_STATUS_LABELS.getOrDefault(nvl(w.getStatus()), nvl(w.getStatus(), "未知"));
            statusAgg.merge(label, BigDecimal.ONE, BigDecimal::add);
        }
        List<AnBar> statusBars = barsOf(statusAgg, false);

        // 销售与工资
        BigDecimal salesAmt = BigDecimal.ZERO;
        long salesOrders = 0;
        for (MerchantSalesOrder so : sos) {
            if ("CANCELLED".equals(so.getStatus())) continue;
            salesOrders++;
            if (so.getTotalAmount() != null) salesAmt = salesAmt.add(so.getTotalAmount());
        }
        BigDecimal wageAmt = wages.stream().map(MerchantPieceRateWage::getTotalWage)
                .filter(v -> v != null).reduce(BigDecimal.ZERO, BigDecimal::add);
        long qtyDone = wos.stream().mapToLong(w -> Math.max(0, w.getCompletedQty())).sum();
        long woDone = wos.stream().filter(w -> "COMPLETED".equals(w.getStatus())).count();

        model.addAttribute("stats", ListStats.of(
                ListStats.stat("工单总数", wos.size()),
                ListStats.stat("已完工单", woDone, "ok"),
                ListStats.stat("完工总件数", qtyDone, "accent"),
                ListStats.stat("质检合格率", passRate, "ok"),
                ListStats.stat("库存总值", "¥" + fmtMoney(invTotal), "accent"),
                ListStats.stat("销售总额", "¥" + fmtMoney(salesAmt), "accent")
        ));
        model.addAttribute("trend", trend);
        model.addAttribute("maxOrders", maxOrders);
        model.addAttribute("maxQty", maxQty);
        model.addAttribute("peakLabel", peak == null ? "" : peak.getLabel());
        model.addAttribute("peakOrders", peak == null ? 0 : peak.getOrders());
        model.addAttribute("rangeLabel", trend.isEmpty() ? "—" : trend.get(0).getLabel() + " ~ " + trend.get(trend.size() - 1).getLabel());
        model.addAttribute("defectBars", defectBars);
        model.addAttribute("categoryBars", barsOf(catAgg, true));
        model.addAttribute("statusBars", statusBars);
        model.addAttribute("topMaterials", barsOf(matValueAgg, true).subList(0, Math.min(5, matValueAgg.size())));
        model.addAttribute("inspected", inspected);
        model.addAttribute("defective", defective);
        model.addAttribute("passRate", passRate);
        model.addAttribute("defectRate", defectRate);
        model.addAttribute("qcCount", qcs.size());
        model.addAttribute("invTotal", "¥" + fmtMoney(invTotal));
        model.addAttribute("lowStockCount", lowStockCount);
        model.addAttribute("salesOrders", salesOrders);
        model.addAttribute("salesAmt", "¥" + fmtMoney(salesAmt));
        model.addAttribute("wageAmt", "¥" + fmtMoney(wageAmt));
        model.addAttribute("pageTitle", "数据分析");
        return "erp/analytics";
    }

    private static String fmtMoney(BigDecimal v) {
        return (v == null ? BigDecimal.ZERO : v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    /** 把聚合 Map 转成带占比的条形视图模型（按数值降序，百分比服务端算好）。 */
    private static List<AnBar> barsOf(Map<String, BigDecimal> agg, boolean money) {
        BigDecimal max = agg.values().stream().max(BigDecimal::compareTo).orElse(BigDecimal.ZERO);
        List<AnBar> bars = new ArrayList<>();
        for (Map.Entry<String, BigDecimal> e : agg.entrySet()) {
            int pct = max.compareTo(BigDecimal.ZERO) > 0
                    ? e.getValue().multiply(BigDecimal.valueOf(100)).divide(max, 0, RoundingMode.HALF_UP).intValue()
                    : 0;
            String disp = money ? "¥" + fmtMoney(e.getValue()) : e.getValue().toPlainString();
            bars.add(new AnBar(e.getKey(), disp, pct));
        }
        bars.sort((a, b) -> b.getPct() - a.getPct());
        return bars;
    }

    private static List<AnBar> barsOfCount(Map<String, Long> agg) {
        Map<String, BigDecimal> bd = new LinkedHashMap<>();
        agg.forEach((k, v) -> bd.put(k, BigDecimal.valueOf(v)));
        return barsOf(bd, false);
    }

    @GetMapping("/analytics/export")
    @ResponseBody
    public String exportCsv(jakarta.servlet.http.HttpServletResponse resp) {
        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", "attachment; filename=\"production-report.csv\"");
        return erpService.exportProductionCsv(MerchantSessionUtils.currentFactoryId());
    }

    // ===== 打印 =====
    @GetMapping("/print/{orderId}")
    @ResponseBody
    public String printOrder(@PathVariable Long orderId,
                             @RequestParam(required = false, defaultValue = "A4") String format) {
        // 从SpectacleOrder获取订单数据
        SpectacleOrder order = orderRepo.findById(orderId).orElse(null);
        Map<String, String> data = new LinkedHashMap<>();
        if (order != null) {
            data.put("订单号", order.getOrderNo() != null ? order.getOrderNo() : "-");
            data.put("客户姓名", order.getConsumerName() != null ? order.getConsumerName() : "-");
            data.put("联系电话", order.getConsumerPhone() != null ? order.getConsumerPhone() : "-");
            data.put("订单状态", order.getStatus() != null ? order.getStatus() : "-");
            data.put("订单来源", order.getOrderSource() != null ? order.getOrderSource() : "-");
            if (order.getFrameName() != null) data.put("镜架", order.getFrameName());
            if (order.getLensName() != null) data.put("镜片", order.getLensName());
            if (order.getFramePrice() != null) data.put("镜架价格", "¥" + order.getFramePrice());
            if (order.getLensPrice() != null) data.put("镜片价格", "¥" + order.getLensPrice());
            if (order.getProcessingFee() != null) data.put("加工费", "¥" + order.getProcessingFee());
            data.put("订单金额", "¥" + (order.getTotalAmount() != null ? order.getTotalAmount() : BigDecimal.ZERO));
            if (order.getActualPayAmount() != null) data.put("实付金额", "¥" + order.getActualPayAmount());
            if (order.getPaymentMethod() != null) data.put("支付方式", order.getPaymentMethod());
            if (order.getPayTime() != null) data.put("支付时间", order.getPayTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            if (order.getCreatedAt() != null) data.put("下单时间", order.getCreatedAt().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")));
            // 验光处置单信息
            if (order.getRightSph() != null || order.getLeftSph() != null) {
                data.put("右眼(SPH/CYL/AXIS)", 
                    (order.getRightSph() != null ? order.getRightSph() : "-") + " / " +
                    (order.getRightCyl() != null ? order.getRightCyl() : "-") + " / " +
                    (order.getRightAxis() != null ? order.getRightAxis() : "-"));
                data.put("左眼(SPH/CYL/AXIS)", 
                    (order.getLeftSph() != null ? order.getLeftSph() : "-") + " / " +
                    (order.getLeftCyl() != null ? order.getLeftCyl() : "-") + " / " +
                    (order.getLeftAxis() != null ? order.getLeftAxis() : "-"));
                if (order.getLeftPd() != null) data.put("瞳距(PD)", order.getLeftPd().toString());
            }
            // 门店信息
            if (order.getStoreId() != null) {
                Store store = storeRepo.findById(order.getStoreId()).orElse(null);
                if (store != null) {
                    data.put("门店", store.getStoreName() != null ? store.getStoreName() : "-");
                }
            }
            if (order.getNotes() != null && !order.getNotes().isEmpty()) data.put("备注", order.getNotes());
        }

        // 根据格式设置参数
        int pageWidth;
        String fontSize;
        String padding;
        String titleSize;
        String borderStyle;
        String formatName;

        switch (format.toUpperCase()) {
            case "58" -> {
                pageWidth = 58;
                fontSize = "10px";
                padding = "5px";
                titleSize = "14px";
                borderStyle = "border-bottom: 1px dashed #333";
                formatName = "58mm小票";
            }
            case "80" -> {
                pageWidth = 80;
                fontSize = "12px";
                padding = "8px";
                titleSize = "16px";
                borderStyle = "border-bottom: 1px solid #333";
                formatName = "80mm小票";
            }
            default -> {
                pageWidth = 210;
                fontSize = "14px";
                padding = "20px";
                titleSize = "20px";
                borderStyle = "border: 1px solid #333";
                formatName = "A4";
            }
        }

        StringBuilder html = new StringBuilder();
        html.append("<!DOCTYPE html><html><head><meta charset='UTF-8'>");
        html.append("<script src='https://cdn.jsdelivr.net/npm/jsbarcode@3.11.5/dist/JsBarcode.all.min.js'></script>");
        html.append("<style>");
        html.append("*{box-sizing:border-box;margin:0;padding:0}");
        html.append("html{background:#f5f5f5;min-height:100%}");
        html.append("body{font-family:'Helvetica Neue',Arial,'Microsoft YaHei',sans-serif;font-size:").append(fontSize).append(";padding:").append(padding).append(";width:").append(pageWidth).append("mm;min-height:100vh;margin:0 auto;background:#fff;border:1px solid #ddd;box-shadow:0 0 10px rgba(0,0,0,0.1);color:#000;line-height:1.4}");
        html.append(".receipt-header{text-align:center;margin-bottom:12px;padding-bottom:10px;border-bottom:2px solid #000}");
        html.append(".store-name{font-size:").append(titleSize).append(";font-weight:bold;letter-spacing:1px}");
        html.append(".store-name-en{font-size:").append(fontSize).append(";color:#333;font-weight:normal;letter-spacing:0.5px}");
        html.append(".store-info{font-size:").append(fontSize).append(";color:#555;margin-top:6px;line-height:1.5}");
        html.append(".receipt-title{text-align:center;font-size:").append(fontSize).append(";font-weight:bold;margin:10px 0;padding:6px 0;border-top:1px dashed #000;border-bottom:1px dashed #000;letter-spacing:2px}");
        html.append(".order-meta{display:flex;justify-content:space-between;margin:8px 0;font-size:").append(fontSize).append("}");
        html.append(".order-meta .label{color:#555}");
        html.append(".order-meta .value{font-weight:bold}");
        html.append(".items-table{width:100%;border-collapse:collapse;margin:10px 0;font-size:").append(fontSize).append("}");
        html.append(".items-table th{border-bottom:1px solid #000;padding:6px 4px;text-align:left;font-weight:bold}");
        html.append(".items-table td{padding:5px 4px;border-bottom:1px dotted #ccc}");
        html.append(".items-table .qty{text-align:center;width:12%}");
        html.append(".items-table .price{text-align:right;width:18%}");
        html.append(".items-table .subtotal{text-align:right;width:18%;font-weight:bold}");
        html.append(".items-table .item-name{font-weight:bold}");
        html.append(".items-table .item-name-en{font-size:").append(fontSize).append(";color:#666;font-weight:normal}");
        html.append(".totals{margin:10px 0;font-size:").append(fontSize).append("}");
        html.append(".total-row{display:flex;justify-content:space-between;padding:3px 0}");
        html.append(".total-row.grand{border-top:2px solid #000;border-bottom:2px solid #000;padding:8px 0;font-size:").append(titleSize).append(";font-weight:bold}");
        html.append(".total-row .label{color:#333}");
        html.append(".total-row .value{font-weight:bold}");
        html.append(".payment-info{margin:10px 0;padding:8px 0;border-top:1px dashed #000;font-size:").append(fontSize).append("}");
        html.append(".payment-row{display:flex;justify-content:space-between;padding:2px 0}");
        html.append(".footer{text-align:center;margin-top:12px;padding-top:10px;border-top:2px solid #000;font-size:").append(fontSize).append("}");
        html.append(".footer .thanks{font-weight:bold;margin-bottom:4px}");
        html.append(".footer .thanks-en{color:#555;margin-bottom:6px}");
        html.append(".footer .policy{font-size:").append(fontSize).append(";color:#666;line-height:1.5}");
        html.append(".barcode{text-align:center;margin:10px 0;font-family:'Courier New',monospace;letter-spacing:2px}");
        html.append(".no-print{display:block}");
        html.append("@media print{html{background:#fff}body{margin:0;padding:5mm;border:none;box-shadow:none;min-height:auto}.no-print{display:none}@page{size:").append(pageWidth).append("mm auto;margin:0}}");
        html.append("</style>");
        html.append("</head><body>");

        // 工厂店头部
        html.append("<div class='receipt-header'>");
        html.append("<div class='store-name'>LensCabin 眼镜</div>");
        html.append("<div class='store-name-en'>LensCabin Eyewear</div>");
        html.append("<div class='store-info'>");
        html.append("Demo门店-旗舰店<br>");
        html.append("Demo Flagship Store<br>");
        html.append("电话 Tel: 400-888-8888<br>");
        html.append("地址 Address: 上海市浦东新区");
        html.append("</div>");
        html.append("</div>");

        // 收据标题
        html.append("<div class='receipt-title'>销售收据 / SALES RECEIPT</div>");

        // 订单元信息
        html.append("<div class='order-meta'>");
        html.append("<span><span class='label'>订单号 Order#:</span> <span class='value'>").append(data.getOrDefault("订单号", "-")).append("</span></span>");
        html.append("<span><span class='label'>日期 Date:</span> <span class='value'>").append(data.getOrDefault("下单时间", "-")).append("</span></span>");
        html.append("</div>");
        html.append("<div class='order-meta'>");
        html.append("<span><span class='label'>收银员 Cashier:</span> <span class='value'>Admin</span></span>");
        html.append("<span><span class='label'>门店 Store:</span> <span class='value'>").append(data.getOrDefault("门店", "-")).append("</span></span>");
        html.append("</div>");

        // 商品明细
        html.append("<table class='items-table'>");
        html.append("<thead><tr><th>商品 Item</th><th class='qty'>数量 Qty</th><th class='price'>单价 Price</th><th class='subtotal'>小计 Amount</th></tr></thead>");
        html.append("<tbody>");

        // 镜架
        if (data.containsKey("镜架")) {
            html.append("<tr>");
            html.append("<td><div class='item-name'>").append(data.get("镜架")).append("</div><div class='item-name-en'>Frame</div></td>");
            html.append("<td class='qty'>1</td>");
            html.append("<td class='price'>").append(data.getOrDefault("镜架价格", "-")).append("</td>");
            html.append("<td class='subtotal'>").append(data.getOrDefault("镜架价格", "-")).append("</td>");
            html.append("</tr>");
        }

        // 镜片
        if (data.containsKey("镜片")) {
            html.append("<tr>");
            html.append("<td><div class='item-name'>").append(data.get("镜片")).append("</div><div class='item-name-en'>Lens</div></td>");
            html.append("<td class='qty'>1</td>");
            html.append("<td class='price'>").append(data.getOrDefault("镜片价格", "-")).append("</td>");
            html.append("<td class='subtotal'>").append(data.getOrDefault("镜片价格", "-")).append("</td>");
            html.append("</tr>");
        }

        // 加工费
        if (data.containsKey("加工费")) {
            html.append("<tr>");
            html.append("<td><div class='item-name'>加工费</div><div class='item-name-en'>Processing Fee</div></td>");
            html.append("<td class='qty'>1</td>");
            html.append("<td class='price'>").append(data.get("加工费")).append("</td>");
            html.append("<td class='subtotal'>").append(data.get("加工费")).append("</td>");
            html.append("</tr>");
        }

        html.append("</tbody></table>");

        // 金额汇总
        html.append("<div class='totals'>");
        html.append("<div class='total-row'><span class='label'>小计 Subtotal</span><span class='value'>").append(data.getOrDefault("订单金额", "-")).append("</span></div>");
        html.append("<div class='total-row'><span class='label'>折扣 Discount</span><span class='value'>¥0.00</span></div>");
        html.append("<div class='total-row'><span class='label'>税费 Tax</span><span class='value'>¥0.00</span></div>");
        html.append("<div class='total-row grand'><span class='label'>总计 TOTAL</span><span class='value'>").append(data.getOrDefault("实付金额", data.getOrDefault("订单金额", "-"))).append("</span></div>");
        html.append("</div>");

        // 支付信息
        html.append("<div class='payment-info'>");
        html.append("<div class='payment-row'><span>支付方式 Payment:</span><span>").append(data.getOrDefault("支付方式", "现金 Cash")).append("</span></div>");
        html.append("<div class='payment-row'><span>支付时间 Paid:</span><span>").append(data.getOrDefault("支付时间", "-")).append("</span></div>");
        html.append("<div class='payment-row'><span>订单状态 Status:</span><span>").append(data.getOrDefault("订单状态", "-")).append("</span></div>");
        html.append("</div>");

        // 客户信息
        html.append("<div class='payment-info'>");
        html.append("<div class='payment-row'><span>客户 Customer:</span><span>").append(data.getOrDefault("客户姓名", "-")).append("</span></div>");
        html.append("<div class='payment-row'><span>电话 Phone:</span><span>").append(data.getOrDefault("联系电话", "-")).append("</span></div>");
        html.append("</div>");

        // 条形码
        html.append("<div class='barcode'>");
        html.append("<svg id='barcode'></svg>");
        html.append("<div style='font-family:monospace;letter-spacing:2px;margin-top:4px;font-size:").append(fontSize).append("'>").append(data.getOrDefault("订单号", "000000")).append("</div>");
        html.append("</div>");

        // 底部
        html.append("<div class='footer'>");
        html.append("<div class='thanks'>感谢您的惠顾！</div>");
        html.append("<div class='thanks-en'>Thank you for your purchase!</div>");
        html.append("<div class='policy'>");
        html.append("退换货政策：7天内凭此收据可退换<br>");
        html.append("Return Policy: 7-day return with this receipt<br>");
        html.append("客服热线 Hotline: 400-888-8888<br>");
        html.append("官网 Website: www.lenscabin.com");
        html.append("</div>");
        html.append("</div>");

        // 打印按钮（非打印时显示）
        html.append("<div style='text-align:center;margin-top:20px' class='no-print'>");
        html.append("<button onclick='window.print()' style='padding:10px 30px;font-size:14px;cursor:pointer;background:#000;color:#fff;border:none;border-radius:4px'>打印 Print</button>");
        html.append("</div>");

        // 生成条形码的JavaScript
        html.append("<script>");
        html.append("window.onload = function() {");
        html.append("  var orderNo = '").append(data.getOrDefault("订单号", "000000")).append("';");
        html.append("  JsBarcode('#barcode', orderNo, {");
        html.append("    format: 'CODE128',");
        html.append("    width: 2,");
        html.append("    height: 50,");
        html.append("    displayValue: false,");
        html.append("    margin: 0");
        html.append("  });");
        html.append("};");
        html.append("</script>");

        html.append("</body></html>");
        return html.toString();
    }

    // ===== AI 助手 =====
    @GetMapping("/agent")
    public String aiAgent(Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<Map<String, Object>> schedule = aiAgent.suggestSchedule(fId);
        Map<String, Object> quality = aiAgent.analyzeQuality(fId);
        List<Map<String, Object>> replenish = aiAgent.suggestReplenishment(fId);
        String summary = aiAgent.generateProductionSummary(fId);
        @SuppressWarnings("unchecked")
        Map<String, Long> defectCats = (Map<String, Long>) quality.getOrDefault("defectByCategory", Map.of());
        model.addAttribute("schedule", schedule);
        model.addAttribute("quality", quality);
        model.addAttribute("qualityBars", barsOfCount(defectCats));
        model.addAttribute("replenish", replenish);
        model.addAttribute("summary", summary);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("待排产工单", schedule.size(), "warn"),
                ListStats.stat("补货建议", replenish.size(), "danger"),
                ListStats.stat("检验件数", quality.getOrDefault("totalInspected", 0), "accent"),
                ListStats.stat("不良件数", quality.getOrDefault("totalDefective", 0), "warn"),
                ListStats.stat("不良率", quality.getOrDefault("defectRate", "—"), "accent"),
                ListStats.stat("质检单数", quality.getOrDefault("inspectionCount", 0), "ok")
        ));
        model.addAttribute("pageTitle", "AI助手");
        return "erp/agent";
    }

    @GetMapping("/agent/price-suggest")
    @ResponseBody
    public Map<String, Object> priceSuggest(String productName) {
        return aiAgent.suggestPrice(MerchantSessionUtils.currentFactoryId(), productName);
    }

    // ===== 智能库存助手（对话式） =====
    @PostMapping("/agent/inventory-chat")
    @ResponseBody
    public Map<String, Object> inventoryChat(@RequestBody Map<String, Object> body,
                                              jakarta.servlet.http.HttpSession httpSession) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        String message = (String) body.getOrDefault("message", "");
        @SuppressWarnings("unchecked")
        Map<String, Object> session = (Map<String, Object>) httpSession.getAttribute("inventoryChat");
        if (session == null) {
            session = new java.util.LinkedHashMap<>();
        }
        // 确认必须在调用对话引擎前判定：step 3 的文本回复 ready 恒为 false，
        // 旧代码 `message.equals("确认") && result.get("ready")` 永远进不来，确认分支是死代码。
        boolean isConfirm = "确认".equals(message.trim())
                && Integer.valueOf(3).equals(session.get("step"))
                && session.get("operation") != null;
        Map<String, Object> result = aiAgent.processInventoryChat(fId, message, session);
        result.put("operation", session.get("operation"));
        result.put("materialName", session.get("materialName"));
        result.put("qty", session.get("qty"));
        httpSession.setAttribute("inventoryChat", session);

        if (isConfirm) {
            String op = (String) session.get("operation");
            Long matId = (Long) session.get("materialId");
            int qty = session.get("qty") instanceof Number ? ((Number) session.get("qty")).intValue() : 0;
            try {
                if (matId != null && matId > 0) {
                    erpService.recordTransaction(fId, matId, op, qty, null, "AI助手", "AI智能" + op);
                } else if (matId != null && matId == -1L && "STOCKTAKE".equals(op)) {
                    for (MerchantMaterial m : erpService.getMaterials(fId, null)) {
                        erpService.recordTransaction(fId, m.getId(), "STOCKTAKE", 0, "AI盘点", "AI助手", "AI智能盘点");
                    }
                }
                result.put("reply", "✅ 操作已完成！" + (matId != null && matId > 0 ?
                        "物料已" + ("INBOUND".equals(op) ? "入库" : "出库") : "盘点已记录"));
                result.put("done", true);
                result.put("ready", false);
                httpSession.removeAttribute("inventoryChat");
            } catch (Exception e) {
                result.put("reply", "❌ 操作失败: " + e.getMessage());
            }
        }
        return result;
    }

    // ===== 库存操作单据审核 =====
    @GetMapping("/inv-ops")
    public String inventoryOps(@RequestParam(defaultValue = "PENDING") String status, Model model) {
        Long fId = MerchantSessionUtils.currentFactoryId();
        List<MerchantInventoryOp> all = erpService.getPendingOps(fId, null);
        model.addAttribute("ops", erpService.getPendingOps(fId, status));
        model.addAttribute("status", status);
        // 指标卡统计口径：全厂库存单据全量（不受状态筛选影响）
        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long approvedCount = all.stream().filter(o -> "APPROVED".equals(o.getStatus())).count();
        long rejectedCount = all.stream().filter(o -> "REJECTED".equals(o.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("单据总数", all.size()),
                ListStats.stat("待审核", pendingCount, "warn"),
                ListStats.stat("已通过", approvedCount, "ok"),
                ListStats.stat("已驳回", rejectedCount, "danger")
        ));
        model.addAttribute("pageTitle", "库存单据审核");
        return "erp/inv-ops";
    }

    @PostMapping("/inv-ops/approve/{id}")
    public String approveOp(@PathVariable Long id, String remark, RedirectAttributes ra) {
        erpService.approveOp(id, "管理员", remark);
        ra.addFlashAttribute("success", "单据已审核通过，库存已更新");
        return "redirect:/merchant/erp/inv-ops";
    }

    @PostMapping("/inv-ops/reject/{id}")
    public String rejectOp(@PathVariable Long id, String remark, RedirectAttributes ra) {
        erpService.rejectOp(id, "管理员", remark);
        ra.addFlashAttribute("success", "单据已驳回");
        return "redirect:/merchant/erp/inv-ops";
    }

    // ===== 文件上传 =====
    @PostMapping("/upload")
    @ResponseBody
    public Map<String, Object> uploadFile(@RequestParam("file") org.springframework.web.multipart.MultipartFile file) {
        Map<String, Object> r = new java.util.LinkedHashMap<>();
        if (file.isEmpty()) { r.put("success", false); r.put("message", "文件为空"); return r; }
        try {
            String dateDir = java.time.LocalDate.now().toString().replace("-", "");
            String ext = "";
            String origName = file.getOriginalFilename();
            if (origName != null && origName.contains(".")) ext = origName.substring(origName.lastIndexOf("."));
            String filename = java.util.UUID.randomUUID().toString().substring(0, 12) + ext;
            java.nio.file.Path saveDir = java.nio.file.Paths.get("/data/lenscabin/uploads", dateDir);
            java.nio.file.Files.createDirectories(saveDir);
            java.nio.file.Path target = saveDir.resolve(filename);
            file.transferTo(target.toFile());
            String url = "/uploads/" + dateDir + "/" + filename;
            r.put("success", true); r.put("url", url); r.put("message", "上传成功");
        } catch (Exception e) {
            r.put("success", false); r.put("message", "上传失败: " + e.getMessage());
        }
        return r;
    }
}
