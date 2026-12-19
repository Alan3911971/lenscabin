package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.ShippingZone;
import com.lenscabin.common.repository.ShippingZoneRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

@Controller
@RequestMapping("/admin/store/shipping")
public class ShippingController {

    private final ShippingZoneRepository zoneRepo;

    public ShippingController(ShippingZoneRepository zoneRepo) {
        this.zoneRepo = zoneRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model m) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<ShippingZone> zones = zoneRepo.findByStoreId(storeId);
        long activeCount = zones.stream().filter(z -> "ACTIVE".equals(z.getStatus())).count();
        BigDecimal minFree = zones.stream()
                .map(ShippingZone::getFreeThreshold)
                .filter(v -> v != null && v.compareTo(BigDecimal.ZERO) > 0)
                .min(BigDecimal::compareTo).orElse(null);
        m.addAttribute("zones", zones);
        m.addAttribute("activeCount", activeCount);
        m.addAttribute("minFree", minFree);
        m.addAttribute("stats", ListStats.of(
                ListStats.stat("运费模板", zones.size(), "accent"),
                ListStats.stat("生效中", activeCount, "ok"),
                ListStats.stat("最低包邮门槛", minFree != null ? String.format("¥%.2f", minFree) : "未设置", "warn")
        ));
        m.addAttribute("pageTitle", "运费设置");
        return "admin/store/shipping/list";
    }

    @GetMapping("/add")
    public String add(Model m) {
        ShippingZone zone = new ShippingZone();
        zone.setStoreId(SessionUtils.currentStoreIdOrDefault());
        m.addAttribute("zone", zone);
        m.addAttribute("pageTitle", "新增运费模板");
        return "admin/store/shipping/form";
    }

    @GetMapping("/edit/{id}")
    public String edit(@PathVariable Long id, Model m, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        ShippingZone zone = zoneRepo.findById(id).orElse(null);
        if (zone == null || !storeId.equals(zone.getStoreId())) {
            ra.addFlashAttribute("error", "运费模板不存在或不属于当前门店");
            return "redirect:/admin/store/shipping/";
        }
        m.addAttribute("zone", zone);
        m.addAttribute("pageTitle", "编辑运费模板");
        return "admin/store/shipping/form";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String zoneName,
                       @RequestParam BigDecimal baseFee,
                       @RequestParam BigDecimal perKgFee,
                       @RequestParam(required = false) BigDecimal freeThreshold,
                       @RequestParam(defaultValue = "3") int estimatedDays,
                       RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        ShippingZone z = id != null ? zoneRepo.findById(id).orElse(new ShippingZone()) : new ShippingZone();
        if (id != null && !storeId.equals(z.getStoreId())) {
            ra.addFlashAttribute("error", "无权修改其他门店的运费模板");
            return "redirect:/admin/store/shipping/";
        }
        z.setStoreId(storeId);
        z.setZoneName(zoneName.trim());
        z.setBaseFee(baseFee);
        z.setPerKgFee(perKgFee);
        z.setFreeThreshold(freeThreshold);
        z.setEstimatedDays(Math.max(1, Math.min(30, estimatedDays)));
        if (z.getStatus() == null) z.setStatus("ACTIVE");
        zoneRepo.save(z);
        ra.addFlashAttribute("success", "运费模板「" + zoneName.trim() + "」已保存");
        return "redirect:/admin/store/shipping/";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        ShippingZone z = zoneRepo.findById(id).orElse(null);
        if (z == null || !storeId.equals(z.getStoreId())) {
            ra.addFlashAttribute("error", "运费模板不存在");
            return "redirect:/admin/store/shipping/";
        }
        z.setStatus("ACTIVE".equals(z.getStatus()) ? "INACTIVE" : "ACTIVE");
        zoneRepo.save(z);
        ra.addFlashAttribute("success", "已" + ("ACTIVE".equals(z.getStatus()) ? "启用" : "停用") + "「" + z.getZoneName() + "」");
        return "redirect:/admin/store/shipping/";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        ShippingZone z = zoneRepo.findById(id).orElse(null);
        if (z == null || !storeId.equals(z.getStoreId())) {
            ra.addFlashAttribute("error", "运费模板不存在");
            return "redirect:/admin/store/shipping/";
        }
        zoneRepo.delete(z);
        ra.addFlashAttribute("success", "已删除运费模板「" + z.getZoneName() + "」");
        return "redirect:/admin/store/shipping/";
    }
}
