package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.OutboundOrder;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.OutboundOrderRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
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
 * 商家后台 — 出库管理（总仓出库 + 门店出库单统一入口）
 *
 * <p>2026-12-27（LC-OUT-MERGE-1227）：原「总仓出库」(/merchant/warehouse/outbound)、
 * 「配货出库与结算」(/merchant/inventory/transfers?direction=outbound) 与「出库管理」
 * (/merchant/inventory/outbounds) 三处入口并存，前两处共用 lc_transfer_order、后者用
 * lc_outbound_order，造成菜单重复、口径分散。合并到本页后：
 * - 商家管理员（FACTORY_ADMIN）：默认「总仓出库」视图（TransferOrder 全链路含结算汇总），
 *   可切换「门店出库单」视图（OutboundOrder）；
 * - 门店角色：仅「门店出库单」视图（本店范围），配货对账仍留在 /merchant/inventory/transfers?direction=inbound。
 * 旧路由均 302 到本页，保证仪表盘与历史书签不失效。</p>
 */
@Controller
@RequestMapping("/merchant/inventory/outbounds")
public class MerchantOutboundController {

    private static final DateTimeFormatter DT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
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

    private final OutboundOrderRepository outboundRepo;
    private final StoreStaffRepository staffRepo;
    private final TransferService transferService;
    private final MerchantStoreScope storeScope;

    public MerchantOutboundController(OutboundOrderRepository outboundRepo,
                                      StoreStaffRepository staffRepo,
                                      TransferService transferService,
                                      MerchantStoreScope storeScope) {
        this.outboundRepo = outboundRepo;
        this.staffRepo = staffRepo;
        this.transferService = transferService;
        this.storeScope = storeScope;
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

    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreStaff> staffList = storeId != null
                ? staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId)
                : List.of();
        model.addAttribute("staffList", staffList);
        model.addAttribute("pageTitle", "出库管理 - 新增门店出库单");
        return "outbound-create";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) String recipient,
                       @RequestParam(required = false) String outboundDate,
                       @RequestParam(required = false) String outboundType,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        OutboundOrder o = new OutboundOrder();
        o.setStoreId(storeId);
        String orderNo = "CK" + System.currentTimeMillis();
        o.setOrderNo(orderNo);
        o.setOutboundType(outboundType != null && !outboundType.isEmpty() ? outboundType : "SALE");
        o.setCreatedBy(recipient);
        o.setStatus("PENDING");
        o.setItemsJson(itemsJson);
        o.setRemark(remark);
        o.setCreatedAt(LocalDateTime.now());
        try {
            if (itemsJson != null && !itemsJson.isEmpty()) {
                com.fasterxml.jackson.databind.JsonNode items = new com.fasterxml.jackson.databind.ObjectMapper().readTree(itemsJson);
                int totalQty = 0;
                BigDecimal totalAmount = BigDecimal.ZERO;
                for (com.fasterxml.jackson.databind.JsonNode item : items) {
                    int qty = item.has("quantity") ? item.get("quantity").asInt(1) : 1;
                    BigDecimal price = item.has("price") ? BigDecimal.valueOf(item.get("price").asDouble(0)) : BigDecimal.ZERO;
                    totalQty += qty;
                    totalAmount = totalAmount.add(price.multiply(BigDecimal.valueOf(qty)));
                }
                o.setTotalQty(totalQty);
                o.setTotalAmount(totalAmount);
            }
        } catch (Exception ignored) {
            // 无效 itemsJson 不阻断建单，由明细页核对
        }
        outboundRepo.save(o);
        ra.addFlashAttribute("success", "门店出库单已创建：" + orderNo);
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

    private static <T> List<T> nzList(List<T> list) {
        return list == null ? List.of() : list;
    }
}
