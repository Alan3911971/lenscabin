package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.FaceRecommend;
import com.lenscabin.common.entity.PrescriptionPackage;
import com.lenscabin.common.entity.PriceZone;
import com.lenscabin.common.repository.FaceRecommendRepository;
import com.lenscabin.common.repository.PrescriptionPackageRepository;
import com.lenscabin.common.repository.PriceZoneRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.util.List;

@Controller
@RequestMapping("/admin/store/market")
public class StoreMarketController {

    private final PriceZoneRepository zoneRepo;
    private final FaceRecommendRepository faceRepo;
    private final PrescriptionPackageRepository pkgRepo;

    public StoreMarketController(PriceZoneRepository zoneRepo, FaceRecommendRepository faceRepo,
                                 PrescriptionPackageRepository pkgRepo) {
        this.zoneRepo = zoneRepo;
        this.faceRepo = faceRepo;
        this.pkgRepo = pkgRepo;
    }

    @GetMapping("/price-zone")
    public String priceZoneList(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<PriceZone> zones = zoneRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("zones", zones);
        int active = 0;
        for (PriceZone z : zones) {
            if ("ACTIVE".equals(z.getStatus())) active++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("价格专区", zones.size()),
                ListStats.stat("启用中", active, "ok"),
                ListStats.stat("停用", zones.size() - active, "warn")
        ));
        model.addAttribute("pageTitle", "价格专区");
        return "admin/store/market/price-zone";
    }

    @PostMapping("/price-zone/save")
    public String priceZoneSave(@RequestParam(required = false) Long id, @RequestParam String zoneName,
                                @RequestParam(defaultValue = "0") int sortOrder,
                                @RequestParam(required = false) String description, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        PriceZone z = id != null ? zoneRepo.findById(id).orElse(new PriceZone()) : new PriceZone();
        z.setStoreId(storeId);
        z.setZoneName(zoneName);
        z.setSortOrder(sortOrder);
        z.setDescription(description);
        zoneRepo.save(z);
        ra.addFlashAttribute("success", "价格专区已保存");
        return "redirect:/admin/store/market/price-zone";
    }

    @PostMapping("/price-zone/toggle/{id}")
    public String priceZoneToggle(@PathVariable Long id, RedirectAttributes ra) {
        zoneRepo.findById(id).ifPresent(z -> { z.setStatus("ACTIVE".equals(z.getStatus()) ? "DISABLED" : "ACTIVE"); zoneRepo.save(z); });
        ra.addFlashAttribute("success", "状态已切换");
        return "redirect:/admin/store/market/price-zone";
    }

    @GetMapping("/face-recommend")
    public String faceList(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<FaceRecommend> faces = faceRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("faces", faces);
        int active = 0;
        for (FaceRecommend f : faces) {
            if ("ACTIVE".equals(f.getStatus())) active++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("推荐规则", faces.size()),
                ListStats.stat("启用中", active, "ok"),
                ListStats.stat("停用", faces.size() - active, "warn")
        ));
        model.addAttribute("pageTitle", "脸型推荐");
        return "admin/store/market/face-recommend";
    }

    @PostMapping("/face-recommend/save")
    public String faceSave(@RequestParam(required = false) Long id, @RequestParam String faceType,
                           @RequestParam(required = false) String frameType, @RequestParam String title,
                           @RequestParam(required = false) String description, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        FaceRecommend f = id != null ? faceRepo.findById(id).orElse(new FaceRecommend()) : new FaceRecommend();
        f.setStoreId(storeId);
        f.setFaceType(faceType);
        f.setFrameType(frameType);
        f.setTitle(title);
        f.setDescription(description);
        faceRepo.save(f);
        ra.addFlashAttribute("success", "脸型推荐已保存");
        return "redirect:/admin/store/market/face-recommend";
    }

    @PostMapping("/face-recommend/toggle/{id}")
    public String faceToggle(@PathVariable Long id, RedirectAttributes ra) {
        faceRepo.findById(id).ifPresent(f -> { f.setStatus("ACTIVE".equals(f.getStatus()) ? "DISABLED" : "ACTIVE"); faceRepo.save(f); });
        ra.addFlashAttribute("success", "状态已切换");
        return "redirect:/admin/store/market/face-recommend";
    }

    @GetMapping("/package")
    public String pkgList(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<PrescriptionPackage> packages = pkgRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("packages", packages);
        int active = 0;
        for (PrescriptionPackage p : packages) {
            if ("ACTIVE".equals(p.getStatus())) active++;
        }
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("配镜套餐", packages.size()),
                ListStats.stat("上架中", active, "ok"),
                ListStats.stat("已下架", packages.size() - active, "warn")
        ));
        model.addAttribute("pageTitle", "配镜套餐");
        return "admin/store/market/package-list";
    }

    @PostMapping("/package/save")
    public String pkgSave(@RequestParam(required = false) Long id, @RequestParam String packageName,
                          @RequestParam(required = false) String description, @RequestParam(required = false) BigDecimal price,
                          RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        PrescriptionPackage p = id != null ? pkgRepo.findById(id).orElse(new PrescriptionPackage()) : new PrescriptionPackage();
        p.setStoreId(storeId);
        p.setPackageName(packageName);
        p.setDescription(description);
        p.setPrice(price);
        pkgRepo.save(p);
        ra.addFlashAttribute("success", "配镜套餐已保存");
        return "redirect:/admin/store/market/package";
    }

    @PostMapping("/package/toggle/{id}")
    public String pkgToggle(@PathVariable Long id, RedirectAttributes ra) {
        pkgRepo.findById(id).ifPresent(p -> { p.setStatus("ACTIVE".equals(p.getStatus()) ? "DISABLED" : "ACTIVE"); pkgRepo.save(p); });
        ra.addFlashAttribute("success", "状态已切换");
        return "redirect:/admin/store/market/package";
    }
}
