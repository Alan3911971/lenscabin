package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

@Controller
@RequestMapping("/admin/store/guide")
public class StoreGuideController {

    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreFrameInventoryRepository inventoryRepo;
    private final SpectacleOrderRepository orderRepo;
    private final TryonRecordRepository tryonRecordRepo;
    private final StoreRepository storeRepo;

    public StoreGuideController(GuideProfileRepository guideRepo,
                                 StoreStaffRepository staffRepo,
                                 StoreFrameInventoryRepository inventoryRepo,
                                 SpectacleOrderRepository orderRepo,
                                 TryonRecordRepository tryonRecordRepo,
                                 StoreRepository storeRepo) {
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
        this.inventoryRepo = inventoryRepo;
        this.orderRepo = orderRepo;
        this.tryonRecordRepo = tryonRecordRepo;
        this.storeRepo = storeRepo;
    }

    @GetMapping({"/", ""})
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<GuideProfile> guides = guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        // 填充 staff 信息
        for (GuideProfile g : guides) {
            staffRepo.findById(g.getStaffId()).ifPresent(s -> {
                String name = s.getRealName() != null && !s.getRealName().isBlank() ? s.getRealName().trim() : null;
                String phone = s.getPhone() != null && !s.getPhone().isBlank() ? s.getPhone().trim() : null;
                if (name == null && phone == null) {
                    g.setNotes("店员 #" + s.getId());
                } else if (phone == null) {
                    g.setNotes(name);
                } else if (name == null) {
                    g.setNotes(phone);
                } else {
                    g.setNotes(name + " · " + phone);
                }
            });
        }
        model.addAttribute("guides", guides);
        model.addAttribute("storeId", storeId);
        // 列表页标准块指标：全量导购口径
        java.math.BigDecimal totalSales = guides.stream()
                .map(g -> g.getTotalSales() != null ? g.getTotalSales() : java.math.BigDecimal.ZERO)
                .reduce(java.math.BigDecimal.ZERO, java.math.BigDecimal::add);
        int totalOrders = guides.stream().mapToInt(GuideProfile::getTotalOrders).sum();
        long boundDevices = guides.stream().filter(g -> g.getTryonDeviceId() != null).count();
        long activeGuides = guides.stream().filter(g -> "ACTIVE".equals(g.getStatus())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("导购人数", guides.size(), "accent"),
                ListStats.stat("累计销售", "¥" + totalSales.setScale(2, java.math.RoundingMode.HALF_UP)),
                ListStats.stat("累计订单", totalOrders),
                ListStats.stat("已绑定试戴机", boundDevices, "ok"),
                ListStats.stat("启用中", activeGuides, "ok")));
        return "admin/store/guide/list";
    }

    @GetMapping("/add")
    public String addForm(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<StoreStaff> staffList = staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("staffList", staffList);
        model.addAttribute("guide", new GuideProfile());
        return "admin/store/guide/form";
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model) {
        GuideProfile guide = guideRepo.findById(id).orElse(null);
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<StoreStaff> staffList = staffRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("staffList", staffList);
        model.addAttribute("guide", guide);
        return "admin/store/guide/form";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam Long staffId,
                       @RequestParam(defaultValue = "GUIDE") String guideType,
                       @RequestParam(defaultValue = "true") boolean canChangePrice,
                       @RequestParam(defaultValue = "true") boolean canViewInventory,
                       @RequestParam(defaultValue = "false") boolean canOperateDevice,
                       @RequestParam(required = false) String notes,
                       RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        GuideProfile guide;
        if (id != null) {
            guide = guideRepo.findById(id).orElse(new GuideProfile());
        } else {
            guide = new GuideProfile();
            guide.setStoreId(storeId);
        }
        guide.setStaffId(staffId);
        guide.setGuideType(guideType);
        guide.setCanChangePrice(canChangePrice);
        guide.setCanViewInventory(canViewInventory);
        guide.setCanOperateDevice(canOperateDevice);
        guide.setNotes(notes);
        guideRepo.save(guide);

        // 更新 StoreStaff 的 guideProfileId
        staffRepo.findById(staffId).ifPresent(s -> {
            s.setGuideProfileId(guide.getId());
            staffRepo.save(s);
        });

        ra.addFlashAttribute("msg", "导购保存成功");
        return "redirect:/admin/store/guide/";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        GuideProfile guide = guideRepo.findById(id).orElse(null);
        if (guide != null) {
            staffRepo.findById(guide.getStaffId()).ifPresent(s -> model.addAttribute("staff", s));
            // 统计该导购的订单
            List<SpectacleOrder> orders = orderRepo.findByStaffId(guide.getStaffId());
            model.addAttribute("orders", orders);
            model.addAttribute("orderCount", orders.size());
        }
        model.addAttribute("guide", guide);
        return "admin/store/guide/detail";
    }
}

