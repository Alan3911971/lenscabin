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
import java.util.List;

/**
 * 商家后台 — 总仓出库管理（独立于门店后台）
 * FACTORY_ADMIN专用：管理所有门店仓库的出库调拨
 */
@Controller
@RequestMapping("/merchant/warehouse")
public class MerchantWarehouseController {

    private static final Logger log = LoggerFactory.getLogger(MerchantWarehouseController.class);

    private final TransferService transferService;
    private final StoreRepository storeRepo;

    public MerchantWarehouseController(TransferService transferService, StoreRepository storeRepo) {
        this.transferService = transferService;
        this.storeRepo = storeRepo;
    }

    /** 总仓出库列表 */
    @GetMapping("/outbound")
    public String outboundList(@RequestParam(required = false) String status,
                               Model model) {
        List<TransferOrder> all = transferService.getAllTransfers();

        // 指标卡统计口径：全量总仓出库单（状态筛选之前），不随下方筛选条件变化
        long statTotal = all.size();
        long pendingCount = all.stream().filter(o -> "PENDING".equals(o.getStatus())).count();
        long confirmedCount = all.stream().filter(o -> "CONFIRMED".equals(o.getStatus())).count();
        long statCancelled = all.stream().filter(o -> "CANCELLED".equals(o.getStatus())).count();
        int statQty = all.stream().mapToInt(o -> o.getTotalQty() != null ? o.getTotalQty() : 0).sum();
        BigDecimal statAmount = all.stream()
                .map(o -> o.getTotalAmount() != null ? o.getTotalAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .setScale(2, RoundingMode.HALF_UP);

        if (status != null && !status.isEmpty()) {
            all = all.stream().filter(o -> status.equals(o.getStatus())).collect(java.util.stream.Collectors.toList());
        }

        model.addAttribute("orders", all);
        model.addAttribute("status", status);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("confirmedCount", confirmedCount);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("出库单总数", statTotal),
                ListStats.stat("待门店确认", pendingCount, "warn"),
                ListStats.stat("已完成出库", confirmedCount, "ok"),
                ListStats.stat("已取消", statCancelled),
                ListStats.stat("出库总数量", statQty + " 件", "accent"),
                ListStats.stat("出库总金额", "¥" + statAmount, "accent")
        ));
        model.addAttribute("pageTitle", "总仓出库");
        return "warehouse-outbound";
    }

    /** 新建总仓出库单页面 */
    @GetMapping("/outbound/create")
    public String createForm(Model model) {
        List<Store> stores = storeRepo.findAll();
        model.addAttribute("stores", stores);
        model.addAttribute("fromStoreId", stores.isEmpty() ? null : stores.get(0).getId());
        model.addAttribute("pageTitle", "总仓出库 - 新建出库单");
        return "warehouse-outbound-create";
    }

    /** 保存总仓出库单 */
    @PostMapping("/outbound/save")
    public String save(@RequestParam Long fromStoreId,
                       @RequestParam Long toStoreId,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.createTransfer(fromStoreId, toStoreId, itemsJson, remark, operator);
            ra.addFlashAttribute("success", "总仓出库成功，单号: " + order.getTransferNo() + "，等待目标门店确认入库");
        } catch (Exception e) {
            log.error("总仓出库失败", e);
            ra.addFlashAttribute("error", "出库失败: " + e.getMessage());
        }
        return "redirect:/merchant/warehouse/outbound";
    }

    /** 取消出库单 */
    @PostMapping("/outbound/cancel/{id}")
    public String cancel(@PathVariable Long id, RedirectAttributes ra) {
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.cancelTransfer(id, operator);
            ra.addFlashAttribute("success", "出库单已取消，库存已回滚，单号: " + order.getTransferNo());
        } catch (Exception e) {
            log.error("取消出库单失败", e);
            ra.addFlashAttribute("error", "取消失败: " + e.getMessage());
        }
        return "redirect:/merchant/warehouse/outbound";
    }

    /** 出库单详情 */
    @GetMapping("/outbound/{id}")
    public String detail(@PathVariable Long id, Model model) {
        TransferOrder order = transferService.getAllTransfers().stream()
                .filter(o -> o.getId().equals(id)).findFirst().orElse(null);
        if (order == null) {
            return "redirect:/merchant/warehouse/outbound";
        }
        model.addAttribute("order", order);
        model.addAttribute("pageTitle", "出库单详情 - " + order.getTransferNo());
        return "warehouse-outbound-detail";
    }
}
