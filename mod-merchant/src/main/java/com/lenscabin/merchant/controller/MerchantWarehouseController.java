package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.TransferOrder;
import com.lenscabin.common.repository.StoreRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.TransferService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

/**
 * 商家后台 — 旧「总仓出库」路由兼容层
 *
 * <p>2026-12-27（LC-OUT-MERGE-1227）：总仓出库已与「出库管理」合并，
 * 侧栏与仪表盘统一指向 /merchant/inventory/outbounds。本控制器保留旧 URL，
 * 全部 302 到合并后的出库管理，保证 bookmark / 外部链接 / 历史表单不 404；
 * POST 写路径仍走同一 TransferService，杜绝第二套业务口径。</p>
 */
@Controller
@RequestMapping("/merchant/warehouse")
public class MerchantWarehouseController {

    private static final Logger log = LoggerFactory.getLogger(MerchantWarehouseController.class);
    private static final String MERGED_LIST = "redirect:/merchant/inventory/outbounds?tab=warehouse";
    private static final String MERGED_CREATE = "redirect:/merchant/inventory/outbounds/create?mode=TRANSFER_OUT";
    private static final String MERGED_DETAIL = "redirect:/merchant/inventory/transfers/";

    private final TransferService transferService;
    private final StoreRepository storeRepo;

    public MerchantWarehouseController(TransferService transferService, StoreRepository storeRepo) {
        this.transferService = transferService;
        this.storeRepo = storeRepo;
    }

    /** 旧总仓出库列表 → 合并后的出库管理（总仓出库视图） */
    @GetMapping("/outbound")
    public String outboundList() {
        return MERGED_LIST;
    }

    /** 旧新建总仓出库单页面 → 合并后的新建出库单 */
    @GetMapping("/outbound/create")
    public String createForm() {
        return MERGED_CREATE;
    }

    /** 旧保存总仓出库单（写路径仍走同一 TransferService） */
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
        return MERGED_LIST;
    }

    /** 旧取消出库单 */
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
        return MERGED_LIST;
    }

    /** 旧出库单详情 */
    @GetMapping("/outbound/{id}")
    public String detail(@PathVariable Long id) {
        return MERGED_DETAIL + id;
    }
}
