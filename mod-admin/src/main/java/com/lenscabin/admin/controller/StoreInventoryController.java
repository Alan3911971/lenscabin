package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 门店库存管理 Controller
 */
@Controller
@RequestMapping("/admin/store/inventory")
public class StoreInventoryController {

    private final StoreFrameInventoryRepository inventoryRepo;
    private final StoreInventoryLogRepository logRepo;
    private final MerchantProductRepository frameRepository;
    private final StoreRepository storeRepository;

    public StoreInventoryController(StoreFrameInventoryRepository inventoryRepo,
                                    StoreInventoryLogRepository logRepo,
                                    MerchantProductRepository frameRepository,
                                    StoreRepository storeRepository) {
        this.inventoryRepo = inventoryRepo;
        this.logRepo = logRepo;
        this.frameRepository = frameRepository;
        this.storeRepository = storeRepository;
    }

    @GetMapping
    public String list(Model model) {
        List<Store> stores = storeRepository.findAll();
        model.addAttribute("stores", stores);
        model.addAttribute("inventories", inventoryRepo.findAll());
        model.addAttribute("frames", frameRepository.findByFactoryIdAndStatus(
                SessionUtils.currentFactoryId() != null ? SessionUtils.currentFactoryId() : 1L, "ACTIVE"));
        model.addAttribute("pageTitle", "库存管理");
        return "admin/store/inventory-list";
    }

    @GetMapping("/logs/{frameId}")
    public String logs(@PathVariable Long frameId, Model model) {
        List<StoreInventoryLog> logs = logRepo.findByStoreIdOrderByCreatedAtDesc(SessionUtils.currentStoreId());
        model.addAttribute("logs", logs);
        model.addAttribute("frame", frameRepository.findById(frameId).orElse(null));
        model.addAttribute("pageTitle", "库存变更日志");
        return "admin/store/inventory-logs";
    }

    @PostMapping("/inbound")
    public String inbound(@RequestParam Long frameId,
                          @RequestParam int quantity,
                          @RequestParam(required = false) String remark,
                          RedirectAttributes ra) {
        // 查库存
        List<StoreFrameInventory> invs = inventoryRepo.findAll();
        StoreFrameInventory inv = invs.stream()
                .filter(i -> i.getFrameId().equals(frameId))
                .findFirst().orElse(null);
        int before = inv != null ? inv.getQuantity() : 0;

        // 更新库存
        if (inv == null) {
            inv = new StoreFrameInventory();
            inv.setStoreId(SessionUtils.currentStoreId()); inv.setFrameId(frameId);
            MerchantProduct f = frameRepository.findById(frameId).orElse(null);
            inv.setFrameName(f != null ? f.getName() : "未知");
            inv.setQuantity(quantity);
        } else {
            inv.setQuantity(inv.getQuantity() + quantity);
        }
        inventoryRepo.save(inv);

        // 记日志
        StoreInventoryLog log = new StoreInventoryLog();
        log.setStoreId(SessionUtils.currentStoreId()); log.setFrameId(frameId);
        log.setFrameName(inv.getFrameName());
        log.setOperationType("INBOUND");
        log.setQuantity(quantity); log.setBeforeQuantity(before);
        log.setAfterQuantity(inv.getQuantity());
        log.setRemark(remark); log.setOperator("店长");
        logRepo.save(log);

        ra.addFlashAttribute("success", "入库成功，当前库存: " + inv.getQuantity());
        return "redirect:/admin/store/inventory";
    }

    @PostMapping("/outbound")
    public String outbound(@RequestParam Long frameId,
                           @RequestParam int quantity,
                           @RequestParam(required = false) String remark,
                           RedirectAttributes ra) {
        List<StoreFrameInventory> invs = inventoryRepo.findAll();
        StoreFrameInventory inv = invs.stream()
                .filter(i -> i.getFrameId().equals(frameId))
                .findFirst().orElse(null);
        if (inv == null || inv.getQuantity() < quantity) {
            ra.addFlashAttribute("error", "库存不足");
            return "redirect:/admin/store/inventory";
        }
        int before = inv.getQuantity();
        inv.setQuantity(inv.getQuantity() - quantity);
        inventoryRepo.save(inv);

        StoreInventoryLog log = new StoreInventoryLog();
        log.setStoreId(SessionUtils.currentStoreId()); log.setFrameId(frameId);
        log.setFrameName(inv.getFrameName());
        log.setOperationType("OUTBOUND");
        log.setQuantity(-quantity); log.setBeforeQuantity(before);
        log.setAfterQuantity(inv.getQuantity());
        log.setRemark(remark); log.setOperator("店长");
        logRepo.save(log);

        ra.addFlashAttribute("success", "出库成功，当前库存: " + inv.getQuantity());
        return "redirect:/admin/store/inventory";
    }

    @PostMapping("/damage")
    public String damage(@RequestParam Long frameId,
                         @RequestParam int quantity,
                         @RequestParam(required = false) String remark,
                         RedirectAttributes ra) {
        List<StoreFrameInventory> invs = inventoryRepo.findAll();
        StoreFrameInventory inv = invs.stream()
                .filter(i -> i.getFrameId().equals(frameId))
                .findFirst().orElse(null);
        int before = inv != null ? inv.getQuantity() : 0;
        if (inv != null) {
            inv.setQuantity(Math.max(0, inv.getQuantity() - quantity));
            inventoryRepo.save(inv);
        }
        StoreInventoryLog log = new StoreInventoryLog();
        log.setStoreId(SessionUtils.currentStoreId()); log.setFrameId(frameId);
        log.setFrameName(inv != null ? inv.getFrameName() : "");
        log.setOperationType("DAMAGE"); log.setQuantity(-quantity);
        log.setBeforeQuantity(before);
        log.setAfterQuantity(inv != null ? inv.getQuantity() : 0);
        log.setRemark(remark); log.setOperator("店长");
        logRepo.save(log);

        ra.addFlashAttribute("success", "报损成功");
        return "redirect:/admin/store/inventory";
    }
}