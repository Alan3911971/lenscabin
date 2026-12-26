package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.TransferService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 库存调拨管理
 * 商家后台(FACTORY_ADMIN)：总仓出库 - 可选择出库门店和目标门店
 * 门店后台(MANAGER/STAFF)：待确认入库 - 确认后自动入库
 */
@Controller
@RequestMapping("/merchant/inventory/transfers")
public class MerchantTransferController {

    private static final Logger log = LoggerFactory.getLogger(MerchantTransferController.class);

    private final TransferService transferService;
    private final StoreRepository storeRepo;

    public MerchantTransferController(TransferService transferService, StoreRepository storeRepo) {
        this.transferService = transferService;
        this.storeRepo = storeRepo;
    }

    private boolean isFactoryAdmin() {
        String role = MerchantSessionUtils.currentRole();
        return "FACTORY_ADMIN".equals(role) || role == null;
    }

    /** 调拨单列表 */
    @GetMapping("")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String direction,
                       Model model) {
        boolean factoryAdmin = isFactoryAdmin();
        Long storeId = MerchantSessionUtils.currentStoreId();

        // 2026-12-26 角色边界：direction=inbound 的语义是「门店待确认入库」，只允许门店后台访问。
        // 商家后台即便被旧链接/手改参数带进来，也回到自己的配货出库与结算台账，
        // 不会把门店确认页当成商家页面展示（页面标题、流程卡、确认按钮都会串味）。
        if (factoryAdmin && "inbound".equals(direction)) {
            return "redirect:/merchant/inventory/transfers?direction=outbound"
                    + (status != null && !status.isEmpty() ? "&status=" + status : "");
        }

        List<TransferOrder> all;
        if (factoryAdmin) {
            // 商家后台：查看所有调拨单
            all = transferService.getAllTransfers();
        } else {
            // 门店后台：只看当前门店相关的
            if (storeId == null) {
                model.addAttribute("error", "请先选择门店");
                model.addAttribute("pageTitle", "待确认入库");
                return "transfers";
            }
            List<TransferOrder> outbound = transferService.getOutboundTransfers(storeId);
            List<TransferOrder> inbound = transferService.getInboundTransfers(storeId);
            all = Stream.concat(outbound.stream(), inbound.stream())
                    .distinct()
                    .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                    .collect(Collectors.toList());
        }

        // 指标卡统计口径：全量调拨单（方向/状态筛选之前），不随下方筛选条件变化
        long statTotal = all.size();
        long statPending = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long statConfirmed = all.stream().filter(o -> "CONFIRMED".equals(o.getStatus())).count();
        long statCancelled = all.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        int statQty = all.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();
        BigDecimal statAmount = all.stream()
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        if (status != null && !status.isEmpty()) {
            all = all.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if ("outbound".equals(direction)) {
            if (factoryAdmin) {
                // 商家后台总仓出库：显示所有出库单
            } else {
                all = all.stream().filter(o -> storeId.equals(o.getFromStoreId())).collect(Collectors.toList());
            }
        } else if ("inbound".equals(direction)) {
            all = all.stream().filter(o -> !factoryAdmin ? storeId.equals(o.getToStoreId()) : true)
                    .filter(o -> "PENDING".equals(o.getStatus()))
                    .collect(Collectors.toList());
        }

        // 门店后台：待确认入库数量
        long pendingCount = 0;
        if (!factoryAdmin && storeId != null) {
            pendingCount = transferService.getPendingInbound(storeId).size();
        } else if (factoryAdmin) {
            pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        }

        String pageTitle = factoryAdmin ? "总仓出库" : "待确认入库";
        if ("outbound".equals(direction)) pageTitle = "总仓出库";
        if ("inbound".equals(direction)) pageTitle = "待确认入库";

        // 商家后台：按目标门店汇总已确认调拨单的结算台账（全量口径，不受筛选影响）
        List<Map<String, Object>> storeSettlements = new ArrayList<>();
        BigDecimal pendingSettlementTotal = BigDecimal.ZERO;
        BigDecimal settledTotal = BigDecimal.ZERO;
        if (factoryAdmin) {
            Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();
            for (TransferOrder o : all) {
                if (!"CONFIRMED".equals(o.getStatus())) continue;
                Long sid = o.getToStoreId();
                Map<String, Object> row = grouped.get(sid);
                if (row == null) {
                    row = new LinkedHashMap<>();
                    row.put("storeId", sid);
                    row.put("storeName", o.getToStoreName() != null ? o.getToStoreName() : ("门店" + sid));
                    row.put("orderCount", 0);
                    row.put("totalAmount", BigDecimal.ZERO);
                    row.put("settledAmount", BigDecimal.ZERO);
                    grouped.put(sid, row);
                }
                BigDecimal t = o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO;
                BigDecimal p = o.getSettledAmount() != null ? o.getSettledAmount() : BigDecimal.ZERO;
                if ("SETTLED".equals(o.getSettlementStatus())) p = t;
                row.put("orderCount", (Integer) row.get("orderCount") + 1);
                row.put("totalAmount", ((BigDecimal) row.get("totalAmount")).add(t));
                row.put("settledAmount", ((BigDecimal) row.get("settledAmount")).add(p));
                settledTotal = settledTotal.add(p);
                pendingSettlementTotal = pendingSettlementTotal.add(t.subtract(p));
            }
            storeSettlements.addAll(grouped.values());
        }
        model.addAttribute("storeSettlements", storeSettlements);
        model.addAttribute("pendingSettlementTotal", pendingSettlementTotal);
        model.addAttribute("settledTotal", settledTotal);

        model.addAttribute("orders", all);
        model.addAttribute("status", status);
        model.addAttribute("direction", direction);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("currentStoreId", storeId);
        model.addAttribute("factoryAdmin", factoryAdmin);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("调拨单总数", statTotal),
                ListStats.stat(factoryAdmin ? "待门店确认" : "待确认入库", statPending, "warn"),
                ListStats.stat("已确认入库", statConfirmed, "ok"),
                ListStats.stat("已取消", statCancelled),
                ListStats.stat("调拨总数量", statQty + " 件", "accent"),
                ListStats.stat("调拨总金额", "¥" + statAmount, "accent")
        ));
        model.addAttribute("pageTitle", pageTitle);
        return "transfers";
    }

    /** 创建调拨出库单页面 */
    @GetMapping("/create")
    public String create(Model model) {
        boolean factoryAdmin = isFactoryAdmin();
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Store> stores = storeRepo.findAll();

        if (factoryAdmin) {
            // 商家后台：可选择出库门店（默认第一个）和目标门店
            model.addAttribute("stores", stores);
            model.addAttribute("fromStoreId", stores.isEmpty() ? null : stores.get(0).getId());
            model.addAttribute("pageTitle", "总仓出库 - 新建出库单");
        } else {
            // 门店后台：只能从当前门店出库
            if (storeId == null) {
                return "redirect:/merchant/inventory/transfers";
            }
            List<Store> targetStores = stores.stream()
                    .filter(s -> !s.getId().equals(storeId))
                    .collect(Collectors.toList());
            model.addAttribute("stores", targetStores);
            model.addAttribute("fromStoreId", storeId);
            model.addAttribute("pageTitle", "创建调拨出库");
        }
        model.addAttribute("factoryAdmin", factoryAdmin);
        return "transfer-create";
    }

    /** 保存调拨出库单 */
    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long fromStoreId,
                       @RequestParam Long toStoreId,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        boolean factoryAdmin = isFactoryAdmin();
        if (fromStoreId == null) {
            fromStoreId = MerchantSessionUtils.currentStoreId();
        }
        if (fromStoreId == null) {
            ra.addFlashAttribute("error", "请选择出库门店");
            return "redirect:/merchant/inventory/transfers/create";
        }
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.createTransfer(fromStoreId, toStoreId, itemsJson, remark, operator);
            String msg = factoryAdmin ? "总仓出库成功" : "调拨出库成功";
            ra.addFlashAttribute("success", msg + "，单号: " + order.getTransferNo() + "，等待目标门店确认入库");
        } catch (Exception e) {
            log.error("创建调拨单失败", e);
            ra.addFlashAttribute("error", "出库失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/transfers" + (factoryAdmin ? "?direction=outbound" : "");
    }

    /** 门店确认入库（商家后台不得代门店确认） */
    @PostMapping("/confirm/{id}")
    public String confirm(@PathVariable Long id, RedirectAttributes ra) {
        if (isFactoryAdmin()) {
            ra.addFlashAttribute("error", "确认入库由门店后台操作，商家后台只查看配货状态与完成结算");
            return "redirect:/merchant/inventory/transfers?direction=outbound";
        }
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.confirmTransfer(id, operator);
            ra.addFlashAttribute("success", "确认入库成功，单号: " + order.getTransferNo() + "，共" + order.getTotalQty() + "件商品已入库");
        } catch (Exception e) {
            log.error("确认入库失败", e);
            ra.addFlashAttribute("error", "确认入库失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/transfers?direction=inbound";
    }

    /** 商家线下收到款后点「完成结算」 */
    @PostMapping("/settle/{id}")
    public String settle(@PathVariable Long id,
                         @RequestParam(required = false) String amount,
                         @RequestParam(required = false) String payMethod,
                         @RequestParam(required = false) String remark,
                         RedirectAttributes ra) {
        if (!isFactoryAdmin()) {
            ra.addFlashAttribute("error", "只有商家后台可以完成结算");
            return "redirect:/merchant/inventory/transfers?direction=outbound";
        }
        try {
            BigDecimal amt = new BigDecimal(amount == null ? "" : amount.trim());
            TransferOrder order = transferService.completeSettlement(
                    id, amt, payMethod, remark, MerchantSessionUtils.currentUsername());
            String way = payMethod != null && !payMethod.trim().isEmpty() ? payMethod : "线下收款";
            ra.addFlashAttribute("success", "已完成结算，单号: " + order.getTransferNo()
                    + "，本次 ¥" + amt + "（" + way + "）");
        } catch (Exception e) {
            log.error("完成结算失败", e);
            ra.addFlashAttribute("error", "完成结算失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/transfers?direction=outbound";
    }

    /** 取消调拨单 */
    @PostMapping("/cancel/{id}")
    public String cancel(@PathVariable Long id, RedirectAttributes ra) {
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.cancelTransfer(id, operator);
            ra.addFlashAttribute("success", "调拨单已取消，库存已回滚，单号: " + order.getTransferNo());
        } catch (Exception e) {
            log.error("取消调拨失败", e);
            ra.addFlashAttribute("error", "取消失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/transfers" + (isFactoryAdmin() ? "?direction=outbound" : "");
    }

    /** 调拨单详情 */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        boolean factoryAdmin = isFactoryAdmin();
        Long storeId = MerchantSessionUtils.currentStoreId();
        TransferOrder order = null;

        if (factoryAdmin) {
            order = transferService.getAllTransfers().stream()
                    .filter(o -> o.getId().equals(id)).findFirst().orElse(null);
        } else {
            order = transferService.getOutboundTransfers(storeId)
                    .stream().filter(o -> o.getId().equals(id)).findFirst().orElse(null);
            if (order == null) {
                order = transferService.getInboundTransfers(storeId)
                        .stream().filter(o -> o.getId().equals(id)).findFirst().orElse(null);
            }
        }
        if (order == null) {
            return "redirect:/merchant/inventory/transfers";
        }
        model.addAttribute("order", order);
        model.addAttribute("currentStoreId", storeId);
        model.addAttribute("factoryAdmin", factoryAdmin);
        model.addAttribute("pageTitle", "调拨单详情 - " + order.getTransferNo());
        return "transfer-detail";
    }
}
