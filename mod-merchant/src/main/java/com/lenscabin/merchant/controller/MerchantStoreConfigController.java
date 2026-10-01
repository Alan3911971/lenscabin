package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreConfigRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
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
    private final StoreWechatConfigRepository wechatRepo;

    public MerchantStoreConfigController(StoreConfigRepository configRepo,
                                         StoreWechatConfigRepository wechatRepo) {
        this.configRepo = configRepo;
        this.wechatRepo = wechatRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        model.addAttribute("configs", storeId != null ? configRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of());
        model.addAttribute("wechat", storeId != null ? wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig()) : new StoreWechatConfig());
        model.addAttribute("pageTitle", "店铺配置");
        return "store-config";
    }

    /** 微信/公众号/小程序/抖音/模板消息配置：整体保存（原 SaaS 平台后台配置迁移到门店后台） */
    @PostMapping("/wechat-save")
    public String saveWechat(@RequestParam(required = false) String mpAppId,
                             @RequestParam(required = false) String mpAppSecret,
                             @RequestParam(required = false) String mpName,
                             @RequestParam(required = false) String miniAppId,
                             @RequestParam(required = false) String miniAppSecret,
                             @RequestParam(required = false) String miniAppName,
                             @RequestParam(required = false) String templateMsgConfig,
                             @RequestParam(required = false) String autoReplyConfig,
                             @RequestParam(required = false) String douyinAppId,
                             @RequestParam(required = false) String douyinAppSecret,
                             @RequestParam(required = false) String douyinAppName,
                             @RequestParam(required = false) String douyinAppQrcode,
                             @RequestParam(required = false) String douyinServerDomain,
                             RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreWechatConfig c = wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig());
        c.setStoreId(storeId);
        c.setMpAppId(mpAppId); c.setMpAppSecret(mpAppSecret); c.setMpName(mpName);
        c.setMiniAppId(miniAppId); c.setMiniAppSecret(miniAppSecret); c.setMiniAppName(miniAppName);
        c.setTemplateMsgConfig(templateMsgConfig); c.setAutoReplyConfig(autoReplyConfig);
        c.setDouyinAppId(douyinAppId); c.setDouyinAppSecret(douyinAppSecret);
        c.setDouyinAppName(douyinAppName); c.setDouyinAppQrcode(douyinAppQrcode);
        c.setDouyinServerDomain(douyinServerDomain);
        wechatRepo.save(c);
        ra.addFlashAttribute("success", "微信/公众号/小程序/抖音配置保存成功");
        return "redirect:/merchant/store-config";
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