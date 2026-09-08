package com.lenscabin.site.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.util.*;

/**
 * AI试镜舱 Kiosk 前端控制器 (Windows触摸屏)
 * 设备扫码后进入此页面, 全屏试戴
 */
@Controller
@RequestMapping("/tryon/kiosk")
public class KioskController {

    private final TryonDeviceRepository deviceRepo;
    private final FrameRepository frameRepo;
    private final StoreRepository storeRepo;
    private final StoreQuotaTryonRepository tryonQuotaRepo;

    public KioskController(TryonDeviceRepository deviceRepo,
                           FrameRepository frameRepo,
                           StoreRepository storeRepo,
                           StoreQuotaTryonRepository tryonQuotaRepo) {
        this.deviceRepo = deviceRepo;
        this.frameRepo = frameRepo;
        this.storeRepo = storeRepo;
        this.tryonQuotaRepo = tryonQuotaRepo;
    }

    /**
     * Kiosk入口 - 扫码后跳转
     * GET /tryon/kiosk?sn=TC-ABC123
     */
    @GetMapping
    public String kiosk(@RequestParam String sn, Model model) {
        TryonDevice device = deviceRepo.findByDeviceSn(sn).orElse(null);
        if (device == null) {
            model.addAttribute("error", "设备未注册");
            return "kiosk/error";
        }

        Store store = storeRepo.findById(device.getStoreId()).orElse(null);
        StoreQuotaTryon quota = tryonQuotaRepo.findByStoreId(device.getStoreId()).orElse(null);

        // 获取该门店关联商家的镜架目录
        Long factoryId = store != null ? store.getFactoryId() : 1L;
        List<Frame> frames = frameRepo.findByFactoryId(factoryId);

        model.addAttribute("device", device);
        model.addAttribute("store", store);
        model.addAttribute("frames", frames);
        model.addAttribute("quota", quota != null ? quota.getBalance() : 0);
        return "kiosk/index";
    }

    /**
     * 获取镜架列表API (JSON, 供Kiosk JS轮询)
     */
    @GetMapping("/frames")
    @ResponseBody
    public ResponseEntity<Map<String, Object>> getFramesApi(@RequestParam String sn) {
        TryonDevice device = deviceRepo.findByDeviceSn(sn).orElse(null);
        if (device == null) return ResponseEntity.status(404).body(Map.of("success", false));

        Store store = storeRepo.findById(device.getStoreId()).orElse(null);
        Long factoryId = store != null ? store.getFactoryId() : 1L;
        List<Frame> frames = frameRepo.findByFactoryId(factoryId);

        List<Map<String, Object>> list = new ArrayList<>();
        for (Frame f : frames) {
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("id", f.getId());
            item.put("name", f.getName());
            item.put("brand", f.getBrand());
            item.put("image", f.getMainImage());
            item.put("color", f.getFrameColor());
            item.put("shape", f.getFrameShape());
            item.put("material", f.getFrameMaterial());
            item.put("price", f.getRetailPrice());
            list.add(item);
        }

        return ResponseEntity.ok(Map.of("success", true, "frames", list));
    }
}