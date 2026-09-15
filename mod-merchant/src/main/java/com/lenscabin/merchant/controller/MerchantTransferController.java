package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Store;
import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.TransferService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * 商家后台 — 库存调拨管理
 * 总仓/门店A 出库 → 门店B 确认 → 自动入库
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

    /** 调拨单列表 */
    @GetMapping("")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String direction,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        if (storeId == null) {
            model.addAttribute("error", "请先选择门店");
            return "transfers";
        }

        List<TransferOrder> outbound = transferService.getOutboundTransfers(storeId);
        List<TransferOrder> inbound = transferService.getInboundTransfers(storeId);

        // 合并去重
        List<TransferOrder> all = Stream.concat(outbound.stream(), inbound.stream())
                .distinct()
                .sorted((a, b) -> b.getCreatedAt().compareTo(a.getCreatedAt()))
                .collect(Collectors.toList());

        if (status != null && !status.isEmpty()) {
            all = all.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        }
        if ("outbound".equals(direction)) {
            all = all.stream().filter(o -> storeId.equals(o.getFromStoreId())).collect(Collectors.toList());
        } else if ("inbound".equals(direction)) {
            all = all.stream().filter(o -> storeId.equals(o.getToStoreId())).collect(Collectors.toList());
        }

        long pendingCount = transferService.getPendingInbound(storeId).size();

        model.addAttribute("orders", all);
        model.addAttribute("status", status);
        model.addAttribute("direction", direction);
        model.addAttribute("pendingCount", pendingCount);
        model.addAttribute("currentStoreId", storeId);
        model.addAttribute("pageTitle", "库存调拨");
        return "transfers";
    }

    /** 创建调拨出库单页面 */
    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Store> stores = storeRepo.findAll().stream()
                .filter(s -> !s.getId().equals(storeId))
                .collect(Collectors.toList());
        model.addAttribute("stores", stores);
        model.addAttribute("fromStoreId", storeId);
        model.addAttribute("pageTitle", "创建调拨出库");
        return "transfer-create";
    }

    /** 保存调拨出库单 */
    @PostMapping("/save")
    public String save(@RequestParam Long toStoreId,
                       @RequestParam(required = false) String itemsJson,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long fromStoreId = MerchantSessionUtils.currentStoreId();
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.createTransfer(fromStoreId, toStoreId, itemsJson, remark, operator);
            ra.addFlashAttribute("success", "调拨出库成功，单号: " + order.getTransferNo() + "，等待目标门店确认入库");
        } catch (Exception e) {
            log.error("创建调拨单失败", e);
            ra.addFlashAttribute("error", "调拨出库失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/transfers";
    }

    /** 门店确认入库 */
    @PostMapping("/confirm/{id}")
    public String confirm(@PathVariable Long id, RedirectAttributes ra) {
        String operator = MerchantSessionUtils.currentUsername();
        try {
            TransferOrder order = transferService.confirmTransfer(id, operator);
            ra.addFlashAttribute("success", "确认入库成功，单号: " + order.getTransferNo() + "，共" + order.getTotalQty() + "件商品已入库");
        } catch (Exception e) {
            log.error("确认入库失败", e);
            ra.addFlashAttribute("error", "确认入库失败: " + e.getMessage());
        }
        return "redirect:/merchant/inventory/transfers";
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
        return "redirect:/merchant/inventory/transfers";
    }

    /** 调拨单详情 */
    @GetMapping("/{id}")
    public String detail(@PathVariable Long id, Model model) {
        TransferOrder order = transferService.getOutboundTransfers(MerchantSessionUtils.currentStoreId())
                .stream().filter(o -> o.getId().equals(id)).findFirst().orElse(null);
        if (order == null) {
            order = transferService.getInboundTransfers(MerchantSessionUtils.currentStoreId())
                    .stream().filter(o -> o.getId().equals(id)).findFirst().orElse(null);
        }
        if (order == null) {
            return "redirect:/merchant/inventory/transfers";
        }
        model.addAttribute("order", order);
        model.addAttribute("currentStoreId", MerchantSessionUtils.currentStoreId());
        model.addAttribute("pageTitle", "调拨单详情 - " + order.getTransferNo());
        return "transfer-detail";
    }
}
