package com.lenscabin.merchant.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.lenscabin.common.entity.Factory;
import com.lenscabin.common.entity.FactoryWarehouse;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.StoreFrameInventory;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.FactoryRepository;
import com.lenscabin.common.repository.FactoryWarehouseRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreFrameInventoryRepository;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.config.MerchantStoreScope;
import com.lenscabin.merchant.service.TransferService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/**
 * 商家后台 — 出库管理（总仓出库 + 门店出库单统一入口 / 统一新增出库页）。
 *
 * <p>2026-12-27（LC-OUT-MERGE-1227）：原「总仓出库」(/merchant/warehouse/outbound)、
 * 「配货出库与结算」(/merchant/inventory/transfers?direction=outbound) 与「出库管理」
 * (/merchant/inventory/outbounds) 三处入口并存，合并到本页双视图；旧路由 302 兼容。</p>
 *
 * <p>2026-12-28（LC-OUT-CREATE-1228）：把「总仓出库」和「门店出库」的<b>新增</b>也合并成
 * 唯一页面 /merchant/inventory/outbounds/create，用户诉求：出库方式、新建总仓库、
 * 「选择出库门店，才可以选择接收方门店库」。</p>
 *
 * 线上实测（2026-12-28）：lc_factory_warehouse 1 条（WH-F1）、lc_store 4 家 ACTIVE、
 * lc_outbound_order <b>0 条</b>、lc_transfer_order 1 条（from=1 旗舰店 → to=2）、
 * lc_store_frame_inventory 10 条 / 2 家门店。旧新增页真实缺陷：
 * ① outbound-create.html 用 /merchant/products/search-json 的零售价当出库单价，
 *    商品搜索靠 innerHTML 拼接、outboundDate 是死字段、recipient 写进 createdBy、
 *    空单可提交、无出库门店与接收方联动；
 * ② transfer-create.html 商品名称 / 商品ID / 数量 / 成本价全靠手打（模板字符串 +
 *    insertAdjacentHTML），出库门店与目标门店可同选，没有总仓概念；
 * ③ 两处新增页并存，与已合并的列表页口径不一致。
 *
 * 现在：create() 服务端聚合本商家总仓、门店、各门店真实可出库库存池、指标卡与最近单据；
 * save() 按「出库方式」分发到 TransferService（总仓配货）或 OutboundOrder（门店出库），
 * 服务端强制「先出库门店、后接收方门店库」的级联与归属校验，逐项重算汇总并防重复提交。
 */
@Controller
@RequestMapping("/merchant/inventory/outbounds")
public class MerchantOutboundController {

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter TIME_FMT = DateTimeFormatter.ofPattern("MM-dd HH:mm");
    private static final DateTimeFormatter DATE_FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd");

    private static final String MODE_TRANSFER = "TRANSFER_OUT";   // 总仓出库（配货到门店）→ TransferOrder
    private static final String MODE_STORE = "STORE_OUT";         // 门店出库 → OutboundOrder

    private static final Map<String, String> WH_STATUS = Map.of(
            "PENDING", "待门店确认", "CONFIRMED", "已确认", "CANCELLED", "已取消");
    private static final Map<String, String> WH_STATUS_TONE = Map.of(
            "PENDING", "warn", "CONFIRMED", "ok", "CANCELLED", "");
    private static final Map<String, String> STORE_TYPE = Map.of(
            "PROCESS_USE", "加工领用", "SALE", "销售出库", "TRANSFER", "调拨出库",
            "STOCKTAKE_LOSS", "盘亏出库", "DAMAGE", "损耗出库");
    private static final Map<String, String> STORE_TYPE_TONE = Map.of(
            "PROCESS_USE", "accent", "SALE", "danger", "TRANSFER", "accent",
            "STOCKTAKE_LOSS", "warn", "DAMAGE", "warn");
    private static final Map<String, String> STORE_STATUS = Map.of(
            "PENDING", "待审核", "APPROVED", "已出库", "REJECTED", "已驳回", "CANCELLED", "已取消");
    private static final Map<String, String> STORE_STATUS_TONE = Map.of(
            "PENDING", "warn", "APPROVED", "ok", "REJECTED", "danger", "CANCELLED", "");

    private static Map<String, String> outboundTypes() {
        Map<String, String> m = new LinkedHashMap<>();
        m.put("SALE", "销售出库");
        m.put("PROCESS_USE", "加工领用");
        m.put("TRANSFER", "调拨出库");
        m.put("STOCKTAKE_LOSS", "盘亏出库");
        m.put("DAMAGE", "损耗出库");
        return m;
    }

    private static final Map<String, String> OUTBOUND_TYPES = outboundTypes();

    private final OutboundOrderRepository outboundRepo;
    private final TransferService transferService;
    private final MerchantStoreScope storeScope;
    private final StoreRepository storeRepo;
    private final FactoryWarehouseRepository warehouseRepo;
    private final FactoryRepository factoryRepo;
    private final MerchantProductRepository productRepo;
    private final StoreFrameInventoryRepository frameInvRepo;
    private final ObjectMapper objectMapper;

    public MerchantOutboundController(OutboundOrderRepository outboundRepo,
                                      TransferService transferService,
                                      MerchantStoreScope storeScope,
                                      StoreRepository storeRepo,
                                      FactoryWarehouseRepository warehouseRepo,
                                      FactoryRepository factoryRepo,
                                      MerchantProductRepository productRepo,
                                      StoreFrameInventoryRepository frameInvRepo,
                                      ObjectMapper objectMapper) {
        this.outboundRepo = outboundRepo;
        this.transferService = transferService;
        this.storeScope = storeScope;
        this.storeRepo = storeRepo;
        this.warehouseRepo = warehouseRepo;
        this.factoryRepo = factoryRepo;
        this.productRepo = productRepo;
        this.frameInvRepo = frameInvRepo;
        this.objectMapper = objectMapper;
    }

    /** 合并后的出库管理主页：商家双视图，门店单视图 */
    @GetMapping("")
    public String list(@RequestParam(required = false) String tab,
                       @RequestParam(required = false) String whStatus,
                       @RequestParam(required = false) String whKeyword,
                       @RequestParam(required = false) String outboundType,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        boolean factoryAdmin = MerchantSessionUtils.viewAllStores();
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        String activeTab = factoryAdmin && "store".equals(tab) ? "store" : (factoryAdmin ? "warehouse" : "store");

        // ── 视图 A：总仓出库（TransferOrder，仅商家管理员） ────────────────────
        if (factoryAdmin) {
            List<TransferOrder> whAll = nzList(transferService.getAllTransfers());
            long whPending = whAll.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
            long whConfirmed = whAll.stream().filter(o -> "CONFIRMED".equals(o.getStatus())).count();
            long whCancelled = whAll.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
            int whQty = whAll.stream().mapToInt(o -> nz(o.getTotalQty())).sum();
            BigDecimal whAmount = whAll.stream()
                    .map(o -> nvl(o.getTotalAmount()))
                    .reduce(BigDecimal.ZERO, BigDecimal::add)
                    .setScale(2, RoundingMode.HALF_UP);
            model.addAttribute("warehouseStats", ListStats.of(
                    ListStats.stat("出库单总数", whAll.size()),
                    ListStats.stat("待门店确认", whPending, "warn"),
                    ListStats.stat("已确认出库", whConfirmed, "ok"),
                    ListStats.stat("已取消", whCancelled),
                    ListStats.stat("出库总数量", whQty + " 件", "accent"),
                    ListStats.stat("出库总金额", money(whAmount), "accent")
            ));

            // 门店结算汇总（全量已确认单据，不受列表筛选影响）
            Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();
            BigDecimal pendingSettlement = BigDecimal.ZERO;
            BigDecimal settledTotal = BigDecimal.ZERO;
            for (TransferOrder o : whAll) {
                if (!"CONFIRMED".equals(o.getStatus())) continue;
                BigDecimal total = nvl(o.getTotalAmount());
                BigDecimal settled = "SETTLED".equals(o.getSettlementStatus())
                        ? total : o.getSettledAmountSafe();
                Long sid = o.getToStoreId();
                Map<String, Object> row = grouped.get(sid);
                if (row == null) {
                    row = new LinkedHashMap<>();
                    row.put("storeId", sid);
                    row.put("storeName", nz(o.getToStoreName(), "门店 #" + sid));
                    row.put("orderCount", 0);
                    row.put("totalAmount", BigDecimal.ZERO);
                    row.put("settledAmount", BigDecimal.ZERO);
                    grouped.put(sid, row);
                }
                row.put("orderCount", ((Integer) row.get("orderCount")) + 1);
                row.put("totalAmount", ((BigDecimal) row.get("totalAmount")).add(total));
                row.put("settledAmount", ((BigDecimal) row.get("settledAmount")).add(settled));
                settledTotal = settledTotal.add(settled);
                pendingSettlement = pendingSettlement.add(total.subtract(settled).max(BigDecimal.ZERO));
            }
            for (Map<String, Object> row : grouped.values()) {
                row.put("totalText", money((BigDecimal) row.get("totalAmount")));
                row.put("settledText", money((BigDecimal) row.get("settledAmount")));
                row.put("dueText", money(((BigDecimal) row.get("totalAmount"))
                        .subtract((BigDecimal) row.get("settledAmount")).max(BigDecimal.ZERO)));
            }
            model.addAttribute("storeSettlements", new ArrayList<>(grouped.values()));
            model.addAttribute("pendingSettlementTotal", money(pendingSettlement));
            model.addAttribute("settledTotal", money(settledTotal));

            List<TransferOrder> whList = whAll;
            if (whStatus != null && !whStatus.isEmpty()) {
                whList = whList.stream().filter(o -> whStatus.equals(o.getStatus())).collect(Collectors.toList());
            }
            if (whKeyword != null && !whKeyword.trim().isEmpty()) {
                String kw = whKeyword.trim().toLowerCase();
                whList = whList.stream().filter(o ->
                        contains(o.getTransferNo(), kw) || contains(o.getFromStoreName(), kw)
                                || contains(o.getToStoreName(), kw)).collect(Collectors.toList());
            }
            List<Map<String, Object>> whRows = new ArrayList<>();
            for (TransferOrder o : whList) {
                Map<String, Object> r = new LinkedHashMap<>();
                r.put("id", o.getId());
                r.put("transferNo", nz(o.getTransferNo(), "-"));
                r.put("fromStoreName", nz(o.getFromStoreName(), "门店 #" + o.getFromStoreId()));
                r.put("toStoreName", nz(o.getToStoreName(), "门店 #" + o.getToStoreId()));
                r.put("qty", nz(o.getTotalQty()));
                r.put("amount", money(nvl(o.getTotalAmount())));
                r.put("statusLabel", WH_STATUS.getOrDefault(o.getStatus(), "-"));
                r.put("statusTone", WH_STATUS_TONE.getOrDefault(o.getStatus(), ""));
                r.put("settlementLabel", settlementLabel(o));
                r.put("due", o.getDueAmount().setScale(2, RoundingMode.HALF_UP).toPlainString());
                r.put("dueText", money(o.getDueAmount()));
                r.put("createdAt", fmt(o.getCreatedAt()));
                whRows.add(r);
            }
            model.addAttribute("warehouseRows", whRows);
            model.addAttribute("warehouseCount", whAll.size());
            model.addAttribute("whStatus", whStatus);
            model.addAttribute("whKeyword", whKeyword);
        } else {
            model.addAttribute("warehouseCount", 0);
            model.addAttribute("storeSettlements", List.of());
            model.addAttribute("pendingSettlementTotal", money(BigDecimal.ZERO));
            model.addAttribute("settledTotal", money(BigDecimal.ZERO));
            model.addAttribute("warehouseRows", List.of());
        }

        // ── 视图 B：门店出库单（OutboundOrder，按门店范围取数） ────────────────
        List<OutboundOrder> all = scopeId != null
                ? outboundRepo.findByStoreIdOrderByCreatedAtDesc(scopeId)
                : outboundRepo.findAllByOrderByCreatedAtDesc();
        List<OutboundOrder> list = all;
        if (outboundType != null && !outboundType.isEmpty()) {
            list = list.stream().filter(o -> outboundType.equals(o.getOutboundType())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.trim().isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o -> contains(o.getOrderNo(), kw)
                    || contains(o.getRelatedOrderNo(), kw)).collect(Collectors.toList());
        }

        long totalCount = all.size();
        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long approvedCount = all.stream().filter(o -> "APPROVED".equals(o.getStatus())).count();
        long cancelledCount = all.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        int totalQty = all.stream().mapToInt(o -> nz(o.getTotalQty())).sum();
        BigDecimal totalAmount = all.stream()
                .map(o -> nvl(o.getTotalAmount()))
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        List<Map<String, Object>> storeRows = new ArrayList<>();
        for (OutboundOrder o : list) {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("id", o.getId());
            r.put("orderNo", nz(o.getOrderNo(), "-"));
            r.put("storeName", nz(storeScope.namesOf(List.of(o.getStoreId())).get(o.getStoreId()),
                    "门店 #" + o.getStoreId()));
            r.put("typeLabel", STORE_TYPE.getOrDefault(o.getOutboundType(), "-"));
            r.put("typeTone", STORE_TYPE_TONE.getOrDefault(o.getOutboundType(), ""));
            r.put("relatedOrderNo", nz(o.getRelatedOrderNo(), "-"));
            r.put("qty", nz(o.getTotalQty()));
            r.put("amount", money(totalAmount(o)));
            r.put("statusLabel", STORE_STATUS.getOrDefault(o.getStatus(), "-"));
            r.put("statusTone", STORE_STATUS_TONE.getOrDefault(o.getStatus(), ""));
            r.put("createdBy", nz(o.getCreatedBy(), "-"));
            r.put("createdAt", fmt(o.getCreatedAt()));
            storeRows.add(r);
        }
        model.addAttribute("storeRows", storeRows);
        model.addAttribute("storeCount", all.size());
        model.addAttribute("viewAllStores", scopeId == null);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("出库单总数", totalCount),
                ListStats.stat("待审核", pendingCount, "warn"),
                ListStats.stat("已出库", approvedCount, "ok"),
                ListStats.stat("已取消", cancelledCount),
                ListStats.stat("出库总数量", totalQty + " 件", "accent"),
                ListStats.stat("出库成本金额", money(totalAmount), "accent")
        ));
        model.addAttribute("outboundType", outboundType);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("factoryAdmin", factoryAdmin);
        model.addAttribute("activeTab", activeTab);
        model.addAttribute("pageTitle", "出库管理");
        return "outbounds";
    }

    // ==================== 商家总仓（与入库页共用 lc_factory_warehouse，一商家一总仓） ====================

    /** 商家级总仓：一个商家有且只有一个（factory_id 唯一），幂等建档。 */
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

    /** 「新建总仓库」按钮：幂等；新建商家即拥有其唯一新总仓，重复点击不会建第二座。 */
    @PostMapping("/warehouse/create")
    public String createWarehouse(RedirectAttributes ra) {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        FactoryWarehouse before = factoryId == null ? null
                : warehouseRepo.findByFactoryId(factoryId).orElse(null);
        FactoryWarehouse w = ensureTotalWarehouse();
        if (w == null) {
            ra.addFlashAttribute("error", "无法建立总仓：未识别到当前商家");
        } else if (before != null) {
            ra.addFlashAttribute("success", "本商家总仓已存在：" + w.getWarehouseName()
                    + "（一个商家仅一个总仓）");
        } else {
            ra.addFlashAttribute("success", "已创建本商家总仓：" + w.getWarehouseName()
                    + "（编码 " + nvl(w.getWarehouseCode(), "—") + "）");
        }
        return "redirect:/merchant/inventory/outbounds/create";
    }

    // ==================== 统一新增出库页 ====================

    /** 本商家可选门店：商家管理员看全部 ACTIVE 门店，门店角色只看本店。 */
    private List<Store> selectableStores() {
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<Store> stores = factoryId != null
                ? storeRepo.findByFactoryId(factoryId) : storeRepo.findAll();
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        List<Store> out = new ArrayList<>();
        for (Store s : stores) {
            if (s == null || !"ACTIVE".equals(nvl(s.getStatus()))) continue;
            if (factoryId != null && !Objects.equals(s.getFactoryId(), factoryId)) continue;
            if (scopeId != null && !Objects.equals(s.getId(), scopeId)) continue;
            out.add(s);
        }
        return out;
    }

    /** 各门店真实可出库库存池（lc_store_frame_inventory × lc_merchant_product 商品主档）。 */
    private List<Map<String, Object>> poolRows(List<Store> stores) {
        List<Long> ids = stores.stream().map(Store::getId).collect(Collectors.toList());
        List<StoreFrameInventory> invs = ids.isEmpty() ? List.of() : frameInvRepo.findByStoreIdIn(ids);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = factoryId != null
                ? productRepo.findByFactoryId(factoryId) : productRepo.findAll();
        Map<Long, MerchantProduct> productMap = new HashMap<>();
        for (MerchantProduct p : products) if (p != null && p.getId() != null) productMap.put(p.getId(), p);
        Map<Long, String> storeNames = new HashMap<>();
        for (Store s : stores) storeNames.put(s.getId(), nvl(s.getStoreName(), "门店 #" + s.getId()));

        List<Map<String, Object>> rows = new ArrayList<>();
        for (StoreFrameInventory inv : invs) {
            if (inv == null || inv.getFrameId() == null) continue;
            MerchantProduct p = productMap.get(inv.getFrameId());
            if (p == null || !"ACTIVE".equals(nvl(p.getStatus())) || "mall_only".equals(nvl(p.getGoodsScope()))) continue;
            int stock = inv.getQuantity() == null ? 0 : inv.getQuantity();
            BigDecimal cost = p.getCostPrice();
            boolean missing = cost == null || cost.signum() < 0;
            String name = nvl(inv.getFrameName(), nvl(p.getName(), "商品 #" + p.getId()));
            Map<String, Object> m = new HashMap<>();
            m.put("storeId", inv.getStoreId());
            m.put("storeName", storeNames.getOrDefault(inv.getStoreId(), "门店 #" + inv.getStoreId()));
            m.put("id", p.getId());
            m.put("name", name);
            m.put("productCode", nvl(p.getProductCode(), "—"));
            m.put("image", nvl(p.getMainImage()));
            m.put("costValue", missing ? "" : cost.setScale(2, RoundingMode.HALF_UP).toPlainString());
            m.put("costText", missing ? "待填成本价" : money(cost));
            m.put("costMissing", missing);
            m.put("retailText", money(p.getRetailPrice()));
            m.put("stock", stock);
            m.put("searchText", (name + " " + nvl(p.getProductCode())).toLowerCase());
            rows.add(m);
        }
        return rows;
    }

    /** 最近出库单：合并两类真实单据，按时间倒序，供核对单价与数量。 */
    private List<Map<String, Object>> recentOrders() {
        List<Map<String, Object>> all = new ArrayList<>();
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        List<OutboundOrder> outs = scopeId != null
                ? outboundRepo.findByStoreIdOrderByCreatedAtDesc(scopeId)
                : outboundRepo.findAllByOrderByCreatedAtDesc();
        for (OutboundOrder o : outs) {
            Map<String, Object> r = new HashMap<>();
            r.put("orderNo", nvl(o.getOrderNo(), "—"));
            r.put("modeLabel", "门店出库");
            r.put("typeLabel", OUTBOUND_TYPES.getOrDefault(nvl(o.getOutboundType()), nvl(o.getOutboundType(), "—")));
            r.put("statusLabel", STORE_STATUS.getOrDefault(nvl(o.getStatus()), nvl(o.getStatus(), "—")));
            r.put("qtyText", nz(o.getTotalQty()) + " 件");
            r.put("amountText", money(o.getTotalAmount()));
            r.put("createdText", fmtTime(o.getCreatedAt()));
            r.put("sortAt", o.getCreatedAt());
            all.add(r);
        }
        if (scopeId == null) {
            for (TransferOrder o : nzList(transferService.getAllTransfers())) {
                Map<String, Object> r = new HashMap<>();
                r.put("orderNo", nvl(o.getTransferNo(), "—"));
                r.put("modeLabel", "总仓出库");
                r.put("typeLabel", "配货出库");
                r.put("statusLabel", WH_STATUS.getOrDefault(nvl(o.getStatus()), nvl(o.getStatus(), "—")));
                r.put("qtyText", nz(o.getTotalQty()) + " 件");
                r.put("amountText", money(o.getTotalAmount()));
                r.put("createdText", fmtTime(o.getCreatedAt()));
                r.put("sortAt", o.getCreatedAt());
                all.add(r);
            }
        }
        all.sort((a, b) -> {
            LocalDateTime ta = (LocalDateTime) a.get("sortAt");
            LocalDateTime tb = (LocalDateTime) b.get("sortAt");
            if (ta == null && tb == null) return 0;
            if (ta == null) return 1;
            if (tb == null) return -1;
            return tb.compareTo(ta);
        });
        return all.size() > 6 ? new ArrayList<>(all.subList(0, 6)) : all;
    }

    /**
     * 唯一新增出库页：总仓出库与门店出库合并，服务端聚合真实数据，模板零聚合。
     * mode=TRANSFER_OUT 预选「总仓出库」，便于列表页「新建总仓出库单」直达。
     */
    @GetMapping("/create")
    public String create(@RequestParam(required = false) String mode, Model model) {
        List<Store> stores = selectableStores();
        FactoryWarehouse total = ensureTotalWarehouse();
        List<Map<String, Object>> pool = poolRows(stores);

        List<Map<String, Object>> storeOpts = new ArrayList<>();
        for (Store s : stores) {
            Map<String, Object> m = new HashMap<>();
            m.put("id", s.getId());
            m.put("name", nvl(s.getStoreName(), "门店 #" + s.getId()));
            m.put("code", nvl(s.getStoreCode(), "—"));
            m.put("label", nvl(s.getStoreName(), "门店 #" + s.getId()) + "（" + nvl(s.getStoreCode(), "无编码") + "）");
            storeOpts.add(m);
        }
        List<Map<String, Object>> typeOpts = new ArrayList<>();
        for (Map.Entry<String, String> e : OUTBOUND_TYPES.entrySet()) {
            Map<String, Object> m = new HashMap<>();
            m.put("value", e.getKey());
            m.put("label", e.getValue());
            typeOpts.add(m);
        }
        Map<String, Object> totalCard = new HashMap<>();
        totalCard.put("exists", total != null);
        totalCard.put("name", total != null ? nvl(total.getWarehouseName()) : "尚未建立总仓");
        totalCard.put("code", total != null ? nvl(total.getWarehouseCode(), "—") : "—");
        totalCard.put("status", total != null ? nvl(total.getStatus(), "ACTIVE") : "—");
        totalCard.put("factoryId", MerchantSessionUtils.currentFactoryId());

        model.addAttribute("obStores", storeOpts);
        model.addAttribute("obTypes", typeOpts);
        model.addAttribute("obPool", pool);
        model.addAttribute("obTotal", totalCard);
        model.addAttribute("obMode", MODE_TRANSFER.equals(mode) ? MODE_TRANSFER : MODE_STORE);
        model.addAttribute("obRecent", recentOrders());
        model.addAttribute("todayText", LocalDateTime.now().format(DATE_FMT));
        model.addAttribute("factoryAdmin", MerchantSessionUtils.viewAllStores());
        model.addAttribute("pageTitle", "新增出库");

        // 指标卡：全量真实数据（筛选与页面交互之前），不随下拉变化
        Set<Long> distinctProducts = new HashSet<>();
        int stockTotal = 0;
        for (Map<String, Object> p : pool) {
            distinctProducts.add(Long.valueOf(p.get("id").toString()));
            stockTotal += (Integer) p.get("stock");
        }
        long pending = outboundRepo.findAllByOrderByCreatedAtDesc().stream()
                .filter(o -> "PENDING".equals(o.getStatus())).count();
        BigDecimal historyCost = BigDecimal.ZERO;
        for (OutboundOrder o : outboundRepo.findAllByOrderByCreatedAtDesc()) {
            historyCost = historyCost.add(nvl(o.getTotalAmount()));
        }
        for (TransferOrder o : nzList(transferService.getAllTransfers())) {
            historyCost = historyCost.add(nvl(o.getTotalAmount()));
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("可出库门店", stores.size()),
                ListStats.stat("可出库商品", distinctProducts.size(), distinctProducts.isEmpty() ? "warn" : "ok"),
                ListStats.stat("门店库存总量", stockTotal + " 件", "accent"),
                ListStats.stat("待审核出库单", pending, "warn"),
                ListStats.stat("历史出库成本", money(historyCost), "accent")
        ));
        return "outbound-create";
    }

    // ==================== 保存（统一写路径） ====================

    /**
     * 服务端重算明细：不信前端合计，逐项校验商品归属、门店可出库库存、数量与成本价。
     * 输出键同时兼容 TransferService（productId/quantity/costPrice/productName）与
     * OutboundOrder 明细（unitPrice/qty/name）。
     */
    private List<Map<String, Object>> parseItems(String itemsJson, Long fromStoreId) throws Exception {
        List<Map<String, Object>> raw = objectMapper.readValue(nvl(itemsJson, "[]"),
                objectMapper.getTypeFactory().constructCollectionType(List.class, Map.class));
        Map<Long, Integer> stockMap = new HashMap<>();
        Map<Long, String> invName = new HashMap<>();
        for (StoreFrameInventory inv : frameInvRepo.findByStoreId(fromStoreId)) {
            if (inv == null || inv.getFrameId() == null) continue;
            stockMap.put(inv.getFrameId(), inv.getQuantity() == null ? 0 : inv.getQuantity());
            invName.put(inv.getFrameId(), nvl(inv.getFrameName()));
        }
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        List<MerchantProduct> products = factoryId != null
                ? productRepo.findByFactoryId(factoryId) : productRepo.findAll();
        Map<Long, MerchantProduct> productMap = new HashMap<>();
        for (MerchantProduct p : products) if (p != null && p.getId() != null) productMap.put(p.getId(), p);

        List<Map<String, Object>> items = new ArrayList<>();
        for (Map<String, Object> src : raw) {
            if (src == null) continue;
            Object idObj = src.get("productId") != null ? src.get("productId") : src.get("id");
            Object qtyObj = src.get("qty") != null ? src.get("qty") : src.get("quantity");
            Object priceObj = src.get("unitPrice") != null ? src.get("unitPrice")
                    : (src.get("costPrice") != null ? src.get("costPrice") : src.get("price"));
            if (idObj == null) continue;
            Long productId = Long.valueOf(idObj.toString());
            int qty = qtyObj == null ? 0 : Integer.parseInt(qtyObj.toString());
            if (qty <= 0) throw new IllegalArgumentException("出库数量必须大于 0");
            MerchantProduct p = productMap.get(productId);
            if (p == null || !"ACTIVE".equals(nvl(p.getStatus())) || "mall_only".equals(nvl(p.getGoodsScope()))) {
                throw new IllegalArgumentException("商品不在可出库范围：" + productId);
            }
            Integer available = stockMap.get(productId);
            String name = nvl(invName.get(productId), nvl(p.getName(), "商品 #" + productId));
            if (available == null) throw new IllegalArgumentException("出库门店库存中不存在：" + name);
            if (qty > available) throw new IllegalArgumentException("库存不足：" + name + " 当前 " + available + " 件");
            BigDecimal price = priceObj == null || priceObj.toString().isEmpty()
                    ? null : new BigDecimal(priceObj.toString());
            if (price == null) price = p.getCostPrice();
            if (price == null || price.signum() < 0) throw new IllegalArgumentException("出库单价不能为空或负数：" + name);
            price = price.setScale(2, RoundingMode.HALF_UP);

            Map<String, Object> it = new LinkedHashMap<>();
            it.put("productId", productId);
            it.put("id", productId);
            it.put("productName", name);
            it.put("name", name);
            it.put("productCode", nvl(p.getProductCode()));
            it.put("image", nvl(p.getMainImage()));
            it.put("costPrice", price);
            it.put("unitPrice", price);
            it.put("price", price);
            it.put("quantity", qty);
            it.put("qty", qty);
            items.add(it);
        }
        return items;
    }

    /** 校验仓库/门店归属：只认本商家 ACTIVE 门店，杜绝伪造其它商家 id。 */
    private Store resolveStore(Long id) {
        if (id == null) return null;
        Store s = storeRepo.findById(id).orElse(null);
        Long factoryId = MerchantSessionUtils.currentFactoryId();
        if (s == null || !"ACTIVE".equals(nvl(s.getStatus()))) return null;
        if (factoryId != null && !Objects.equals(s.getFactoryId(), factoryId)) return null;
        Long scopeId = MerchantSessionUtils.scopeStoreId();
        if (scopeId != null && !Objects.equals(s.getId(), scopeId)) return null;
        return s;
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) String outboundMode,
                       @RequestParam(required = false) Long fromStoreId,
                       @RequestParam(required = false) Long toStoreId,
                       @RequestParam(required = false) String outboundType,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        String mode = MODE_TRANSFER.equals(outboundMode) ? MODE_TRANSFER : MODE_STORE;
        String back = "redirect:/merchant/inventory/outbounds/create"
                + (MODE_TRANSFER.equals(mode) ? "?mode=TRANSFER_OUT" : "");

        // ① 级联硬闸门：必须先选出库门店，才允许选择接收方门店库
        Store from = resolveStore(fromStoreId);
        if (from == null) {
            ra.addFlashAttribute("error", "请先选择出库门店，再选择接收方门店库");
            return back;
        }
        String type = OUTBOUND_TYPES.containsKey(nvl(outboundType)) ? outboundType : "SALE";
        boolean needReceiver = MODE_TRANSFER.equals(mode) || "TRANSFER".equals(type);
        if (!needReceiver) {
            toStoreId = null;   // 非调拨类不写接收方
        } else if (toStoreId == null) {
            ra.addFlashAttribute("error", "请先选择接收方门店库");
            return back;
        } else if (toStoreId.equals(from.getId())) {
            ra.addFlashAttribute("error", "接收方门店库不能与出库门店相同");
            return back;
        } else if (resolveStore(toStoreId) == null) {
            ra.addFlashAttribute("error", "接收方门店库无效：请选择本商家的门店仓");
            return back;
        }

        // ② 明细逐项重算，不信前端合计
        List<Map<String, Object>> items;
        try {
            items = parseItems(itemsJson, from.getId());
        } catch (IllegalArgumentException e) {
            ra.addFlashAttribute("error", "保存失败：" + e.getMessage());
            return back;
        } catch (Exception e) {
            ra.addFlashAttribute("error", "保存失败：出库商品数据格式不正确");
            return back;
        }
        if (items.isEmpty()) {
            ra.addFlashAttribute("error", "请先选择至少一个出库商品");
            return back;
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
            return back;
        }

        // ③ 防双击/重复提交：10 秒内同方式、同出库门店、同接收方、同明细的待确认单复用
        LocalDateTime threshold = LocalDateTime.now().minusSeconds(10);
        if (MODE_TRANSFER.equals(mode)) {
            for (TransferOrder o : nzList(transferService.getAllTransfers())) {
                if ("PENDING".equals(o.getStatus())
                        && Objects.equals(o.getFromStoreId(), from.getId())
                        && Objects.equals(o.getToStoreId(), toStoreId)
                        && normalizedJson.equals(nvl(o.getItemsJson()))
                        && o.getCreatedAt() != null && o.getCreatedAt().isAfter(threshold)) {
                    ra.addFlashAttribute("success", "已存在相同配货出库单 " + o.getTransferNo() + "，未重复创建");
                    return "redirect:/merchant/inventory/outbounds?tab=warehouse";
                }
            }
        } else {
            for (OutboundOrder o : outboundRepo.findAllByOrderByCreatedAtDesc()) {
                if ("PENDING".equals(o.getStatus())
                        && Objects.equals(o.getStoreId(), from.getId())
                        && Objects.equals(o.getToStoreId(), toStoreId)
                        && Objects.equals(o.getOutboundType(), type)
                        && normalizedJson.equals(nvl(o.getItemsJson()))
                        && o.getCreatedAt() != null && o.getCreatedAt().isAfter(threshold)) {
                    ra.addFlashAttribute("success", "已存在相同出库单 " + o.getOrderNo() + "，未重复创建");
                    return "redirect:/merchant/inventory/outbounds?tab=store";
                }
            }
        }

        String operator = nvl(MerchantSessionUtils.currentUsername(), "系统");
        if (MODE_TRANSFER.equals(mode)) {
            // 总仓出库（配货到门店）：沿用唯一 TransferService 写路径，真实扣减出库门店库存
            try {
                TransferOrder order = transferService.createTransfer(
                        from.getId(), toStoreId, normalizedJson, nvl(remark), operator);
                ra.addFlashAttribute("success", "总仓出库成功，单号 " + order.getTransferNo()
                        + "（" + totalQty + " 件 / " + money(totalAmount) + "），等待目标门店确认收货");
            } catch (Exception e) {
                ra.addFlashAttribute("error", "出库失败：" + e.getMessage());
                return back;
            }
            return "redirect:/merchant/inventory/outbounds?tab=warehouse";
        }

        // 门店出库：保存即写入真实汇总（旧版 retailPrice 当进价、汇总为 NULL 的缺陷根治）
        OutboundOrder o = new OutboundOrder();
        o.setOrderNo("CK" + System.currentTimeMillis());
        o.setStoreId(from.getId());
        o.setToStoreId(toStoreId);
        o.setOutboundType(type);
        o.setStatus("PENDING");
        o.setItemsJson(normalizedJson);
        o.setRemark(nvl(remark));
        o.setCreatedBy(operator);
        o.setTotalQty(totalQty);
        o.setTotalAmount(totalAmount);
        o.setCreatedAt(LocalDateTime.now());
        outboundRepo.save(o);
        ra.addFlashAttribute("success", "出库单已创建：" + o.getOrderNo()
                + "（" + totalQty + " 件 / " + money(totalAmount) + "）");
        return "redirect:/merchant/inventory/outbounds?tab=store";
    }

    // ── 工具方法 ──────────────────────────────────────────────────────────

    private static String settlementLabel(TransferOrder o) {
        if (!"CONFIRMED".equals(o.getStatus())) return "—";
        return "SETTLED".equals(o.getSettlementStatus()) ? "已结算" : "待结算";
    }

    private static BigDecimal nvl(BigDecimal v) {
        return v == null ? BigDecimal.ZERO : v;
    }

    private static int nz(Integer v) {
        return v == null ? 0 : v;
    }

    private static String nvl(String s) {
        return s == null ? "" : s;
    }

    private static String nvl(String s, String fallback) {
        return s == null || s.isEmpty() ? fallback : s;
    }

    private static String nz(String v, String fallback) {
        return v == null || v.trim().isEmpty() ? fallback : v.trim();
    }

    private static boolean contains(String s, String kw) {
        return s != null && s.toLowerCase().contains(kw);
    }

    private static String money(BigDecimal v) {
        return "¥" + nvl(v).setScale(2, RoundingMode.HALF_UP).toPlainString();
    }

    private static BigDecimal totalAmount(OutboundOrder o) {
        return nvl(o.getTotalAmount());
    }

    private static String fmt(LocalDateTime t) {
        return t == null ? "-" : t.format(DT);
    }

    private static String fmtTime(LocalDateTime t) {
        return t == null ? "—" : t.format(TIME_FMT);
    }

    private static <T> List<T> nzList(List<T> list) {
        return list == null ? List.of() : list;
    }
}
