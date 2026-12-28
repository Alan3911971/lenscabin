package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.entity.FactoryWarehouse;
import com.lenscabin.common.entity.InboundOrder;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.FactoryWarehouseRepository;
import com.lenscabin.common.repository.InboundOrderRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 入库管理（2026-12-28 新增入库页重设计 LC-INB-BOARD-1228）。
 *
 * 真实缺陷（线上 lc_inbound_order 4 条、lc_merchant_product 41 个实测）：
 * ① save() 只写 itemsJson，不写 totalQty/totalAmount —— 线上 id=1/2 两列全为 NULL，
 *    列表页「数量/金额」与指标卡「入库总数量」失真，直到 complete() 才补算；
 * ② 单价口径错：商品搜索接口返回的是 retailPrice（零售价），实体 totalAmount 注释是
 *    「入库成本金额」，商品表另有 costPrice（41 个里 30 个已维护）；旧表单把零售价当进价，
 *    线上 id=3 出现「1300 件 / ¥13.00」、id=4「15 件 / ¥0.00」；
 * ③「入库日期」是死字段：InboundOrder 无该列，save() 接收后直接丢弃；
 * ④ 空单/非法明细可提交（itemsJson="[]" 也能建单），且双击会产生两张单；
 * ⑤ complete() 有后端实现，但列表页操作列只有「只读」占位 —— 待审核单永远无法完成入库、库存不增加，
 *    线上 4 张单里 3 张长期 PENDING 即为证据。
 *
 * 现在：create() 服务端聚合商品池/员工/供应商历史/指标卡/最近入库单（模板零聚合、Map 下标访问）；
 * save() 服务端重算并写入 totalQty/totalAmount、校验明细与商品归属、防重复提交；
 * complete() 与 save() 统一 unitPrice 口径；list() 输出中文标签与 ¥ 金额并提供完成入库入口。
 */
@Controller
@RequestMapping("/merchant/inventory/inbounds")
public class MerchantInboundController {

    private final InboundOrderRepository inboundRepo;
    private final StoreStaffRepository staffRepo;
    private final MerchantProductRepository productRepo;
    private final FactoryWarehouseRepository warehouseRepo;
    private final FactoryRepository factoryRepo;
    private final StoreRepository storeRepo;
    private final ObjectMapper objectMapper;
    private final com.lenscabin.merchant.config.MerchantStoreScope storeScope;

    public MerchantInboundController(InboundOrderRepository inboundRepo,
                                     StoreStaffRepository staffRepo,
                                     MerchantProductRepository productRepo,
                                     FactoryWarehouseRepository warehouseRepo,
                                     FactoryRepository factoryRepo,
                                     StoreRepository storeRepo,
                                     ObjectMapper objectMapper,
                                     com.lenscabin.merchant.config.MerchantStoreScope storeScope) {
        this.inboundRepo = inboundRepo;
        this.staffRepo = staffRepo;
        this.productRepo = productRepo;
        this.warehouseRepo = warehouseRepo;
        this.factoryRepo = factoryRepo;
        this.storeRepo = storeRepo;
        this.objectMapper = objectMapper;
        this.storeScope = storeScope;
    }

    private static final Map<String, String> TYPE_LABELS = typeLabels();
    private static final Map<String, String> STATUS_LABELS = statusLabels();
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");

    private static Map<String, String> typeLabels() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("PURCHASE", "采购入库");
        m.put("TRANSFER", "调拨入库");
        m.put("RETURN", "退货入库");
        m.put("STOCKTAKE_PROFIT", "盘盈入库");
        m.put("AI_AUTO", "AI 自动补货");
        return m;
    }

    private static Map<String, String> statusLabels() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("PENDING", "待审核");
        m.put("APPROVED", "已入库");
        m.put("REJECTED", "已驳回");
        m.put("CANCELLED", "已取消");
        return m;
    }

    private static String nvl(String s) { return s == null ? "" : s; }
    private static String nvl(String s, String d) { return s == null || s.isEmpty() ? d : s; }

    private static String money(BigDecimal v) {
        return String.format(Locale.ROOT, "¥%,.2f", v == null ? BigDecimal.ZERO : v);
    }

    private static String fmtTime(LocalDateTime t) {
        return t == null ? "—" : t.format(TIME_FMT);
    }

    /** 商家看全部门店，门店只看本店；写路径仍用 currentStoreId() 落 store_id。 */
    private List<InboundOrder> scopedOrders() {
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        return scopeId != null
                ? inboundRepo.findByStoreIdOrderByCreatedAtDesc(scopeId)
                : inboundRepo.findAllByOrderByCreatedAtDesc();
    }

    /** 可入库商品池：本厂 ACTIVE 且非商城专用（mall_only 不进门店库存）。 */
    private List<MerchantProduct> inboundPool() {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> all = factoryId != null
                ? productRepo.findByFactoryId(factoryId)
                : productRepo.findAll();
        return all.stream()
                .filter(p -> p != null && !"mall_only".equals(nvl(p.getGoodsScope())))
                .filter(p -> "ACTIVE".equals(nvl(p.getStatus())))
                .collect(Collectors.toList());
    }

    // ============================ 商家总仓 ============================

    /**
     * 商家级总仓：一个商家有且只有一个（factory_id 唯一）。
     * 新建商家后首次进入入库管理/新增入库即幂等建立该商家总仓；重复调用不会建第二座。
     */
    private FactoryWarehouse ensureTotalWarehouse() {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId == null) return null;
        FactoryWarehouse w = warehouseRepo.findByFactoryId(factoryId).orElse(null);
        if (w != null) return w;
        Factory f = factoryRepo.findById(factoryId).orElse(null);
        String base = f != null && !nvl(f.getFactoryName()).isEmpty() ? f.getFactoryName() : ("商家 #" + factoryId);
        w = new FactoryWarehouse();
        w.setFactoryId(factoryId);
        w.setWarehouseName(base + "总仓");
        w.setWarehouseCode("WH-F" + factoryId);
        w.setStatus("ACTIVE");
        w.setRemark("商家级总仓，随商家建档自动创建");
        w.setCreatedAt(LocalDateTime.now());
        return warehouseRepo.save(w);
    }

    /** 入库仓库可选项：本商家总仓 + 本商家 ACTIVE 门店仓（每个门店一个独立仓库）。 */
    private List<Map<String, Object>> warehouseOptions(FactoryWarehouse total) {
        List<Map<String, Object>> opts = new ArrayList<>();
        if (total != null) {
            Map<String, Object> m = new HashMap<>();
            m.put("value", "TOTAL:" + total.getId());
            m.put("label", nvl(total.getWarehouseName(), "商家总仓") + "（商家总仓）");
            m.put("typeLabel", "商家总仓");
            m.put("code", nvl(total.getWarehouseCode(), "—"));
            opts.add(m);
        }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (factoryId != null) {
            for (Store s : storeRepo.findByFactoryId(factoryId)) {
                if (s == null || !"ACTIVE".equals(nvl(s.getStatus()))) continue;
                Map<String, Object> m = new HashMap<>();
                m.put("value", "STORE:" + s.getId());
                m.put("label", nvl(s.getStoreName(), "门店") + "（门店仓）");
                m.put("typeLabel", "门店仓");
                m.put("code", nvl(s.getStoreCode(), "—"));
                opts.add(m);
            }
        }
        return opts;
    }

    /** 解析页面提交仓库值，并校验归属本商家，防止伪造其它商家的仓库 id。 */
    private Map<String, Object> resolveWarehouse(String value, FactoryWarehouse total) {
        String v = nvl(value);
        if (v.isEmpty() && total != null) v = "TOTAL:" + total.getId();
        if (v.startsWith("TOTAL:")) {
            if (total == null || !String.valueOf(total.getId()).equals(v.substring(6))) return null;
            Map<String, Object> r = new HashMap<>();
            r.put("warehouseType", "TOTAL");
            r.put("warehouseId", total.getId());
            r.put("warehouseName", nvl(total.getWarehouseName()));
            return r;
        }
        if (v.startsWith("STORE:")) {
            Long id;
            try { id = Long.valueOf(v.substring(6)); } catch (NumberFormatException e) { return null; }
            Store s = storeRepo.findById(id).orElse(null);
            Long factoryId = MerchantSessionUtils.currentFactoryId();
            if (s == null || !Objects.equals(s.getFactoryId(), factoryId)
                    || !"ACTIVE".equals(nvl(s.getStatus()))) return null;
            Map<String, Object> r = new HashMap<>();
            r.put("warehouseType", "STORE");
            r.put("warehouseId", s.getId());
            r.put("warehouseName", nvl(s.getStoreName()));
            return r;
        }
        return null;
    }

    /** 显式建档入口（幂等）：总仓本就随商家自动建立，此接口用于「新建总仓库」按钮与补齐历史商家。 */
    @PostMapping("/warehouse/create")
    public String createWarehouse(RedirectAttributes ra) {
        FactoryWarehouse before = MerchantSessionUtils.currentFactoryId() == null ? null
                : warehouseRepo.findByFactoryId(MerchantSessionUtils.currentFactoryId()).orElse(null);
        FactoryWarehouse w = ensureTotalWarehouse();
        if (w == null) {
            ra.addFlashAttribute("error", "无法建立总仓：未识别到当前商家");
        } else if (before != null) {
            ra.addFlashAttribute("success", "本商家总仓已存在：" + w.getWarehouseName()
                    + "（一个商家仅一个总仓）");
        } else {
            ra.addFlashAttribute("success", "已创建本商家总仓：" + w.getWarehouseName());
        }
        return "redirect:/merchant/inventory/inbounds/create";
    }

    // ============================ 列表 ============================

    @GetMapping("")
    public String list(@RequestParam(required = false) String inboundType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        List<InboundOrder> all = scopedOrders();
        List<InboundOrder> list = all;
        if (inboundType != null && !inboundType.isEmpty()) {
            list = list.stream().filter(o -> inboundType.equals(o.getInboundType())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o -> nvl(o.getOrderNo()).toLowerCase().contains(kw)
                    || nvl(o.getSupplierName()).toLowerCase().contains(kw)).collect(Collectors.toList());
        }

        // 指标卡口径：全量入库单（筛选之前），不随筛选条件变化
        long totalCount = all.size();
        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long approvedCount = all.stream().filter(o -> "APPROVED".equals(o.getStatus())).count();
        int totalQty = all.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();
        BigDecimal totalCost = all.stream().map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        Map<Long, String> storeNames = storeScope.namesOf(
                all.stream().map(InboundOrder::getStoreId).collect(Collectors.toList()));
        List<Map<String, Object>> rows = new ArrayList<>();
        for (InboundOrder o : list) {
            Map<String, Object> r = new HashMap<>();
            r.put("id", o.getId());
            r.put("orderNo", nvl(o.getOrderNo(), "—"));
            r.put("typeLabel", TYPE_LABELS.getOrDefault(nvl(o.getInboundType()), nvl(o.getInboundType(), "—")));
            r.put("statusLabel", STATUS_LABELS.getOrDefault(nvl(o.getStatus()), nvl(o.getStatus(), "—")));
            r.put("statusTone", "PENDING".equals(o.getStatus()) ? "warn" : ("APPROVED".equals(o.getStatus()) ? "ok" : "muted"));
            r.put("statusClass", "PENDING".equals(o.getStatus()) ? "bg-warning text-dark"
                    : ("APPROVED".equals(o.getStatus()) ? "bg-success" : "bg-secondary"));
            r.put("supplierName", nvl(o.getSupplierName(), "—"));
            r.put("warehouseName", nvl(o.getWarehouseName(), "未指定仓库"));
            r.put("warehouseTypeLabel", "TOTAL".equals(o.getWarehouseType()) ? "商家总仓"
                    : ("STORE".equals(o.getWarehouseType()) ? "门店仓" : "—"));
            r.put("qtyText", (o.getTotalQty() != null ? o.getTotalQty() : 0) + " 件");
            r.put("amountText", money(o.getTotalAmount()));
            r.put("createdBy", nvl(o.getCreatedBy(), "—"));
            r.put("createdText", fmtTime(o.getCreatedAt()));
            r.put("storeName", storeNames.getOrDefault(o.getStoreId(), "门店 #" + o.getStoreId()));
            r.put("canComplete", "PENDING".equals(o.getStatus()));
            rows.add(r);
        }

        model.addAttribute("rows", rows);
        model.addAttribute("inboundType", inboundType);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("viewAllStores", MerchantSessionUtils.scopeStoreId() == null);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("入库单总数", totalCount),
                ListStats.stat("待审核", pendingCount, "warn"),
                ListStats.stat("已入库", approvedCount, "ok"),
                ListStats.stat("入库总数量", totalQty + " 件", "accent"),
                ListStats.stat("入库成本总额", money(totalCost), "accent")
        ));
        model.addAttribute("pageTitle", "入库管理");
        return "inbounds";
    }

    // ============================ 新增入库页 ============================

    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<MerchantProduct> pool = inboundPool();
        List<InboundOrder> all = scopedOrders();
        // 商家级总仓：新建商家即拥有其唯一总仓，首次进入本页幂等建档
        FactoryWarehouse total = ensureTotalWarehouse();
        List<Map<String, Object>> warehouses = warehouseOptions(total);
        Map<String, Object> ibTotal = new HashMap<>();
        ibTotal.put("exists", total != null);
        ibTotal.put("name", total != null ? nvl(total.getWarehouseName()) : "尚未建立总仓");
        ibTotal.put("code", total != null ? nvl(total.getWarehouseCode(), "—") : "—");
        ibTotal.put("status", total != null ? nvl(total.getStatus(), "ACTIVE") : "—");
        ibTotal.put("factoryId", MerchantSessionUtils.currentFactoryId());
        model.addAttribute("ibTotal", ibTotal);
        model.addAttribute("ibWarehouses", warehouses);

        // ① 商品池：单价默认取成本价（实体 totalAmount 口径），成本价未维护时由采购人手填
        List<Map<String, Object>> products = new ArrayList<>();
        int costReady = 0;
        int stockTotal = 0;
        for (MerchantProduct p : pool) {
            BigDecimal cost = p.getCostPrice();
            boolean missing = cost == null || cost.signum() <= 0;
            if (!missing) costReady++;
            int stock = p.getStock() != null ? p.getStock() : 0;
            stockTotal += stock;
            Map<String, Object> m = new HashMap<>();
            m.put("id", p.getId());
            m.put("name", nvl(p.getName(), "未命名商品"));
            m.put("productCode", nvl(p.getProductCode(), "—"));
            m.put("image", nvl(p.getMainImage()));
            m.put("costValue", missing ? "" : cost.setScale(2, BigDecimal.ROUND_HALF_UP).toPlainString());
            m.put("costText", missing ? "待填成本价" : money(cost));
            m.put("retailText", money(p.getRetailPrice()));
            m.put("stock", stock);
            m.put("costMissing", missing);
            m.put("searchText", (nvl(p.getName()) + " " + nvl(p.getProductCode())).toLowerCase());
            products.add(m);
        }

        // ② 采购人：本店员工真实姓名/账号，服务端算好中文显示
        List<String> staff = new ArrayList<>();
        if (storeId != null) {
            for (StoreStaff s : staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
                String name = nvl(s.getRealName()).isEmpty() ? nvl(s.getUsername()) : s.getRealName();
                if (!name.isEmpty() && !staff.contains(name)) staff.add(name);
            }
        }

        // ③ 供应商历史：从真实入库单去重，避免每次手打；口径同 scopedOrders
        List<String> suppliers = all.stream()
                .map(InboundOrder::getSupplierName)
                .filter(s -> s != null && !s.trim().isEmpty())
                .map(String::trim).distinct().limit(20).collect(Collectors.toList());

        // ④ 最近入库单：真实数据参考，不是假数字
        List<Map<String, Object>> recent = new ArrayList<>();
        for (InboundOrder o : all.stream().limit(5).collect(Collectors.toList())) {
            Map<String, Object> r = new HashMap<>();
            r.put("orderNo", nvl(o.getOrderNo(), "—"));
            r.put("typeLabel", TYPE_LABELS.getOrDefault(nvl(o.getInboundType()), nvl(o.getInboundType(), "—")));
            r.put("statusLabel", STATUS_LABELS.getOrDefault(nvl(o.getStatus()), nvl(o.getStatus(), "—")));
            r.put("qtyText", (o.getTotalQty() != null ? o.getTotalQty() : 0) + " 件");
            r.put("amountText", money(o.getTotalAmount()));
            r.put("createdText", fmtTime(o.getCreatedAt()));
            recent.add(r);
        }

        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        BigDecimal historyCost = all.stream().filter(o -> "APPROVED".equals(o.getStatus()))
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        model.addAttribute("ibProducts", products);
        model.addAttribute("ibStaff", staff);
        model.addAttribute("ibSuppliers", suppliers);
        model.addAttribute("ibRecent", recent);
        model.addAttribute("todayText", LocalDateTime.now().format(DATE_FMT));
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("可入库商品", products.size()),
                ListStats.stat("已维护成本价", costReady, costReady < products.size() ? "warn" : "ok"),
                ListStats.stat("待审核入库单", pendingCount, "warn"),
                ListStats.stat("现有库存总量", stockTotal + " 件", "accent"),
                ListStats.stat("历史入库成本", money(historyCost), "accent")
        ));
        model.addAttribute("pageTitle", "新增入库");
        return "inbound-create";
    }

    // ============================ 保存 ============================

    /**
     * 服务端重算明细：不信前端合计，逐项校验商品归属、数量与进价，
     * 统一写成 {id, productId, name, productCode, image, unitPrice, price, qty, quantity} 兼容 complete()。
     */
    private List<Map<String, Object>> parseItems(String itemsJson) throws Exception {
        List<Map<String, Object>> raw = objectMapper.readValue(nvl(itemsJson, "[]"),
                objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> src : raw) {
            if (src == null) continue;
            Object idObj = src.get("productId") != null ? src.get("productId") : src.get("id");
            Object qtyObj = src.get("qty") != null ? src.get("qty") : src.get("quantity");
            Object priceObj = src.get("unitPrice") != null ? src.get("unitPrice") : src.get("price");
            if (idObj == null) continue;
            Long productId = Long.valueOf(idObj.toString());
            int qty = qtyObj == null ? 0 : Integer.parseInt(qtyObj.toString());
            BigDecimal price = priceObj == null || priceObj.toString().isEmpty()
                    ? null : new BigDecimal(priceObj.toString());
            if (qty <= 0) throw new IllegalArgumentException("入库数量必须大于 0");
            if (price == null || price.signum() < 0) throw new IllegalArgumentException("入库单价不能为空或负数");
            MerchantProduct p = productRepo.findById(productId).orElse(null);
            if (p == null || !"ACTIVE".equals(nvl(p.getStatus())) || "mall_only".equals(nvl(p.getGoodsScope()))) {
                throw new IllegalArgumentException("商品不在可入库范围：" + productId);
            }
            Map<String, Object> it = new LinkedHashMap<>();
            it.put("id", productId);
            it.put("productId", productId);
            it.put("name", nvl(p.getName()));
            it.put("productCode", nvl(p.getProductCode()));
            it.put("image", nvl(p.getMainImage()));
            it.put("unitPrice", price.setScale(2, BigDecimal.ROUND_HALF_UP));
            it.put("price", price.setScale(2, BigDecimal.ROUND_HALF_UP));
            it.put("qty", qty);
            it.put("quantity", qty);
            items.add(it);
        }
        return items;
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) String supplierName,
                       @RequestParam(required = false) String purchaser,
                       @RequestParam(required = false) String inboundType,
                       @RequestParam(required = false) String warehouse,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        // 2026-12-28：旧表单有「入库日期」，但 InboundOrder 无该列、save 也未写库（死字段）。
        // 现改为页面只读展示制单日期（createdAt 由服务器生成），不再接收 inboundDate。
        Long storeId = MerchantSessionUtils.currentStoreId();
        String type = nvl(inboundType).isEmpty() ? "PURCHASE" : inboundType;
        String supplier = nvl(supplierName).trim();
        if ("PURCHASE".equals(type) && supplier.isEmpty()) {
            ra.addFlashAttribute("error", "采购入库必须填写供应商");
            return "redirect:/merchant/inventory/inbounds/create";
        }
        List<Map<String, Object>> items;
        try {
            items = parseItems(itemsJson);
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", "保存失败：" + e.getMessage());
            return "redirect:/merchant/inventory/inbounds/create";
        } catch (Exception e) {
            ra.addFlashAttribute("error", "保存失败：入库商品数据格式不正确");
            return "redirect:/merchant/inventory/inbounds/create";
        }
        if (items.isEmpty()) {
            ra.addFlashAttribute("error", "请先选择至少一个入库商品");
            return "redirect:/merchant/inventory/inbounds/create";
        }
        Map<String, Object> wh = resolveWarehouse(warehouse, ensureTotalWarehouse());
        if (wh == null) {
            ra.addFlashAttribute("error", "入库仓库无效：请选择本商家总仓或本商家门店仓");
            return "redirect:/merchant/inventory/inbounds/create";
        }

        int totalQty = 0;
        BigDecimal totalAmount = BigDecimal.ZERO;
        for (Map<String, Object> it : items) {
            int qty = ((Number) it.get("qty")).intValue();
            BigDecimal price = (BigDecimal) it.get("unitPrice");
            totalQty += qty;
            totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
        }
        String normalizedJson;
        try {
            normalizedJson = objectMapper.writeValueAsString(items);
        } catch (Exception e) {
            ra.addFlashAttribute("error", "保存失败：明细序列化异常");
            return "redirect:/merchant/inventory/inbounds/create";
        }

        // 防双击/重复提交：10 秒内同门店、同供应商、同明细的待审核单直接复用
        LocalDateTime threshold = LocalDateTime.now().minusSeconds(10);
        for (InboundOrder o : scopedOrders()) {
            if ("PENDING".equals(o.getStatus()) && Objects.equals(o.getStoreId(), storeId)
                    && Objects.equals(o.getWarehouseId(), wh.get("warehouseId"))
                    && Objects.equals(o.getWarehouseType(), wh.get("warehouseType"))
                    && supplier.equals(nvl(o.getSupplierName()))
                    && normalizedJson.equals(nvl(o.getItemsJson()))
                    && o.getCreatedAt() != null && o.getCreatedAt().isAfter(threshold)) {
                ra.addFlashAttribute("success", "已存在相同入库单 " + o.getOrderNo() + "，未重复创建");
                return "redirect:/merchant/inventory/inbounds";
            }
        }

        InboundOrder o = new InboundOrder();
        o.setStoreId(storeId);
        o.setOrderNo("RK" + System.currentTimeMillis());
        o.setSupplierName(supplier.isEmpty() ? null : supplier);
        o.setCreatedBy(nvl(purchaser).isEmpty() ? MerchantSessionUtils.currentUsername() : purchaser.trim());
        o.setInboundType(type);
        o.setWarehouseType((String) wh.get("warehouseType"));
        o.setWarehouseId((Long) wh.get("warehouseId"));
        o.setWarehouseName((String) wh.get("warehouseName"));
        o.setStatus("PENDING");
        o.setItemsJson(normalizedJson);
        o.setRemark(nvl(remark));
        // ★ 保存即写入真实汇总，列表页数量/金额与指标卡不再为 NULL
        o.setTotalQty(totalQty);
        o.setTotalAmount(totalAmount);
        o.setCreatedAt(LocalDateTime.now());
        inboundRepo.save(o);
        ra.addFlashAttribute("success", "入库单已创建：" + o.getOrderNo()
                + "（" + totalQty + " 件 / " + money(totalAmount) + "），待审核后入库");
        return "redirect:/merchant/inventory/inbounds";
    }

    // ============================ 完成入库 ============================

    @PostMapping("/complete/{id}")
    public String complete(@PathVariable Long id, RedirectAttributes ra) {
        InboundOrder o = inboundRepo.findById(id).orElse(null);
        if (o == null) {
            ra.addFlashAttribute("error", "入库单不存在");
            return "redirect:/merchant/inventory/inbounds";
        }
        if (!"PENDING".equals(o.getStatus())) {
            ra.addFlashAttribute("error", "入库单状态不是待审核，无法完成");
            return "redirect:/merchant/inventory/inbounds";
        }
        try {
            // 与 save() 同一口径：unitPrice 优先，qty/quantity 兼容，商品归属二次校验
            List<Map<String, Object>> items = parseItems(o.getItemsJson());
            int totalQty = 0;
            BigDecimal totalAmount = BigDecimal.ZERO;
            for (Map<String, Object> item : items) {
                Long productId = ((Number) item.get("productId")).longValue();
                int qty = ((Number) item.get("qty")).intValue();
                BigDecimal price = (BigDecimal) item.get("unitPrice");
                MerchantProduct product = productRepo.findById(productId).orElse(null);
                if (product != null) {
                    int currentStock = product.getStock() != null ? product.getStock() : 0;
                    product.setStock(currentStock + qty);
                    productRepo.save(product);
                }
                totalQty += qty;
                totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
            }
            o.setStatus("APPROVED");
            o.setTotalQty(totalQty);
            o.setTotalAmount(totalAmount);
            o.setApprovedBy(MerchantSessionUtils.currentUsername());
            o.setApprovedAt(LocalDateTime.now());
            inboundRepo.save(o);
            ra.addFlashAttribute("success", "入库单已完成，共入库 " + totalQty + " 件 / " + money(totalAmount));
        } catch (Exception e) {
            ra.addFlashAttribute("error", "完成入库失败：" + e.getMessage());
        }
        return "redirect:/merchant/inventory/inbounds";
    }
}
