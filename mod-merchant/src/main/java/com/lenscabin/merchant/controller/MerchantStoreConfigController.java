package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.repository.StoreConfigRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 门店后台 — 店铺配置 */
@Controller
@RequestMapping("/merchant/store-config")
public class MerchantStoreConfigController {

    private final StoreConfigRepository configRepo;

    public MerchantStoreConfigController(StoreConfigRepository configRepo) {
        this.configRepo = configRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("configs", storeId != null ? configRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("pageTitle", "店铺配置");
        return "store-config";
    }

    @PostMapping("/save")
    public String save(@RequestParam String configKey,
                       @RequestParam(required = false) String configValue,
                       @RequestParam(required = false) String description,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreConfig c = configRepo.findByStoreIdAndConfigKey(storeId, configKey).orElse(new StoreConfig());
        c.setStoreId(storeId);
        c.setConfigKey(configKey);
        c.setConfigValue(configValue);
        c.setDescription(description);
        configRepo.save(c);
        ra.addFlashAttribute("success", "配置已保存：" + configKey);
        return "redirect:/merchant/store-config";
    }

    @PostMapping("/delete/{id}")
    @ResponseBody
    public Map<String, Object> delete(@PathVariable Long id) {
        Map<String, Object> r = new HashMap<>();
        try {
            configRepo.deleteById(id);
            r.put("success", true);
            r.put("message", "配置已删除");
        } catch (Exception e) {
            r.put("success", false);
            r.put("message", "删除失败：" + e.getMessage());
        }
        return r;
    }
}