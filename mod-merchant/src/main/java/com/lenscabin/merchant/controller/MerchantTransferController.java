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

/**
 * 配货出库与结算（商家后台）/ 配货对账（门店后台）
 * 商家后台(FACTORY_ADMIN)：配货出库 → 查看门店结算汇总 → 线下收款后完成结算
 * 门店后台(MANAGER/STAFF)：配货对账（核对本店配货单与货款结算状态）→ 确认收货自动入库
 * 门店不得新建/取消配货出库单，也不得完成结算。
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

        // 2026-12-26 角色边界：配货出库与结算归商家后台；门店后台只做「配货对账」。
        // 2026-12-27（LC-OUT-MERGE-1227）：商家后台的配货出库视图已并入「出库管理」，
        // 本页现在只服务门店「配货对账」；商家访问旧 direction=outbound 一律 302 到合并页。
        if (factoryAdmin) {
            return "redirect:/merchant/inventory/outbounds?tab=warehouse"
                    + (status != null && !status.isEmpty() ? "&whStatus=" + status : "");
        }
        if ("outbound".equals(direction)) {
            return "redirect:/merchant/inventory/transfers?direction=inbound"
                    + (status != null && !status.isEmpty() ? "&status=" + status : "");
        }

        List<TransferOrder> all;
        if (factoryAdmin) {
            // 商家后台：查看所有配货单
            all = transferService.getAllTransfers();
        } else {
            // 门店后台：只看配货到本店的单据（对账用，含待确认/已确认/已结算全部状态）
            if (storeId == null) {
                model.addAttribute("error", "请先选择门店");
                model.addAttribute("pageTitle", "配货对账");
                return "transfers";
            }
            all = transferService.getInboundTransfers(storeId);
        }

        // 指标卡与汇总卡口径：筛选前的全量单据，不随下方筛选条件变化
        List<TransferOrder> scopeAll = all;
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
        if ("inbound".equals(direction) && !factoryAdmin) {
            // 门店对账视图：本店调入单全部状态可见，待确认收货由「状态=待确认」筛选
            all = all.stream().filter(o -> storeId.equals(o.getToStoreId())).collect(Collectors.toList());
        }

        // 门店后台：待确认收货数量
        long pendingCount = 0;
        if (!factoryAdmin && storeId != null) {
            pendingCount = transferService.getPendingInbound(storeId).size();
        } else if (factoryAdmin) {
            pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        }

        String pageTitle = "配货对账";

        // 商家后台：按目标门店汇总已确认调拨单的结算台账（全量口径，不受筛选影响）
        List<Map<String, Object>> storeSettlements = new ArrayList<>();
        BigDecimal pendingSettlementTotal = BigDecimal.ZERO;
        BigDecimal settledTotal = BigDecimal.ZERO;
        Map<String, Object> myReconciliation = new LinkedHashMap<>();
        if (factoryAdmin) {
            Map<Long, Map<String, Object>> grouped = new LinkedHashMap<>();
            for (TransferOrder o : scopeAll) {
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
        } else if (storeId != null) {
            // 门店后台：只对本店配货单做对账，不持有结算写权限
            BigDecimal confirmedAmount = BigDecimal.ZERO;
            BigDecimal mySettled = BigDecimal.ZERO;
            int confirmedCount = 0;
            String myStoreName = null;
            for (TransferOrder o : scopeAll) {
                if (o.getToStoreName() != null && myStoreName == null) myStoreName = o.getToStoreName();
                if (!"CONFIRMED".equals(o.getStatus())) continue;
                BigDecimal t = o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO;
                BigDecimal p = o.getSettledAmount() != null ? o.getSettledAmount() : BigDecimal.ZERO;
                if ("SETTLED".equals(o.getSettlementStatus())) p = t;
                confirmedAmount = confirmedAmount.add(t);
                mySettled = mySettled.add(p);
                confirmedCount++;
            }
            myReconciliation.put("storeName", myStoreName != null ? myStoreName : ("门店" + storeId));
            myReconciliation.put("orderCount", scopeAll.size());
            myReconciliation.put("confirmedCount", confirmedCount);
            myReconciliation.put("confirmedAmount", confirmedAmount.setScale(2, RoundingMode.HALF_UP));
            myReconciliation.put("settledAmount", mySettled.setScale(2, RoundingMode.HALF_UP));
            myReconciliation.put("dueAmount", confirmedAmount.subtract(mySettled).setScale(2, RoundingMode.HALF_UP));
            myReconciliation.put("pendingCount", pendingCount);
        }
        model.addAttribute("storeSettlements", storeSettlements);
        model.addAttribute("myReconciliation", myReconciliation);
        model.addAttribute("pendingSettlementTotal", pendingSettlementTotal);
        model.addAttribute("settledTotal", settledTotal);

        model.addAttribute("orders", all);
        model.addAttribute("status", status);
        model.addAttribute("direction", direction);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("currentStoreId", storeId);
        model.addAttribute("factoryAdmin", factoryAdmin);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat(factoryAdmin ? "配货单总数" : "本店配货单", statTotal),
                ListStats.stat(factoryAdmin ? "待门店确认" : "待确认收货", statPending, "warn"),
                ListStats.stat("已确认入库", statConfirmed, "ok"),
                ListStats.stat("已取消", statCancelled),
                ListStats.stat("调拨总数量", statQty + " 件", "accent"),
                ListStats.stat("调拨总金额", "¥" + statAmount, "accent")
        ));
        model.addAttribute("pageTitle", pageTitle);
        return "transfers";
    }

    /** 创建配货出库单页面（仅商家后台） */
    @GetMapping("/create")
    public String create(Model model, RedirectAttributes ra) {
        if (!isFactoryAdmin()) {
            ra.addFlashAttribute("error", "配货出库由商家后台操作，门店后台仅可配货对账");
            return "redirect:/merchant/inventory/transfers?direction=inbound";
        }
        List<Store> stores = storeRepo.findAll();
        model.addAttribute("stores", stores);
        model.addAttribute("fromStoreId", stores.isEmpty() ? null : stores.get(0).getId());
        model.addAttribute("factoryAdmin", true);
        model.addAttribute("pageTitle", "出库管理 - 新建总仓出库单");
        return "transfer-create";
    }

    /** 保存调拨出库单 */
    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long fromStoreId,
                       @RequestParam Long toStoreId,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        if (!isFactoryAdmin()) {
            ra.addFlashAttribute("error", "配货出库由商家后台操作，门店后台仅可配货对账");
            return "redirect:/merchant/inventory/transfers?direction=inbound";
        }
        if (fromStoreId == null) {
            ra.addFlashAttribute("error", "请选择出库门店");
            return "redirect:/merchant/inventory/transfers/create";
        }
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.createTransfer(fromStoreId, toStoreId, itemsJson, remark, operator);
            ra.addFlashAttribute("success", "总仓出库成功，单号: " + order.getTransferNo() + "，等待目标门店确认收货");
        } catch (Exception e) {
            log.error("创建调拨单失败", e);
            ra.addFlashAttribute("error", "出库失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/outbounds?tab=warehouse";
    }

    /** 门店确认入库（商家后台不得代门店确认） */
    @PostMapping("/confirm/{id}")
    public String confirm(@PathVariable Long id, RedirectAttributes ra) {
        if (isFactoryAdmin()) {
            ra.addFlashAttribute("error", "确认收货由门店后台对账页操作，商家后台只负责配货出库与完成结算");
            return "redirect:/merchant/inventory/outbounds?tab=warehouse";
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
            ra.addFlashAttribute("error", "只有商家后台可以完成结算，门店后台仅可配货对账");
            return "redirect:/merchant/inventory/transfers?direction=inbound";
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
        return "redirect:/merchant/inventory/outbounds?tab=warehouse";
    }

    /** 取消配货出库单（仅商家后台；门店不得取消商家配货单） */
    @PostMapping("/cancel/{id}")
    public String cancel(@PathVariable Long id, RedirectAttributes ra) {
        if (!isFactoryAdmin()) {
            ra.addFlashAttribute("error", "配货出库与取消由商家后台操作，门店后台仅可配货对账与确认收货");
            return "redirect:/merchant/inventory/transfers?direction=inbound";
        }
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.cancelTransfer(id, operator);
            ra.addFlashAttribute("success", "配货单已取消，库存已回滚，单号: " + order.getTransferNo());
        } catch (Exception e) {
            log.error("取消调拨失败", e);
            ra.addFlashAttribute("error", "取消失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/outbounds?tab=warehouse";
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
            // 门店后台只看配货到本店的单据详情
            order = transferService.getInboundTransfers(storeId)
                    .stream().filter(o -> o.getId().equals(id)).findFirst().orElse(null);
        }
        if (order == null) {
            return "redirect:/merchant/inventory/transfers";
        }
        model.addAttribute("order", order);
        model.addAttribute("currentStoreId", storeId);
        model.addAttribute("factoryAdmin", factoryAdmin);
        model.addAttribute("pageTitle", (factoryAdmin ? "出库管理 - 出库单详情 - " : "配货对账 - 单据详情 - ")
                + order.getTransferNo());
        return "transfer-detail";
    }
}
