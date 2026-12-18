package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreConfig;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreConfigRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** 门店后台 — 工厂店配置 */
@Controller
@RequestMapping("/merchant/store-config")
public class MerchantStoreConfigController {
    private static final Logger log = LoggerFactory.getLogger(MerchantStoreConfigController.class);

    private final StoreConfigRepository configRepo;
    private final StoreWechatConfigRepository wechatRepo;
    private final AiAutomationQueryService queryService;

    public MerchantStoreConfigController(StoreConfigRepository configRepo,
                                         StoreWechatConfigRepository wechatRepo,
                                         AiAutomationQueryService queryService) {
        this.configRepo = configRepo;
        this.wechatRepo = wechatRepo;
        this.queryService = queryService;
    }

    /**
     * 保存公众号配置（mpAppSecret/mpName）——原 MerchantWxBindController#saveConfig 迁入。
     * 门店配置页 store-config.html 的「快速配置公众号」按钮调用；URL 从 /merchant/api/wx/config
     * 收敛到 /merchant/store-config/wx-config。归属校验沿用 resolvePcStore（坑 2026-11-13-05），
     * 绝不回落默认店，避免把 AppSecret 覆盖到 1 号店名下。
     */
    @PostMapping("/wx-config")
    @ResponseBody
    public Map<String, Object> saveWxConfig(@RequestBody Map<String, Object> body, HttpSession session) {
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        try {
            StoreWechatConfig cfg = wechatRepo.findByStoreId(storeId).orElse(null);
            if (cfg == null) {
                cfg = new StoreWechatConfig();
                cfg.setStoreId(storeId);
                cfg.setStatus("ACTIVE");
            }
            if (body.get("mpAppSecret") != null && !body.get("mpAppSecret").toString().trim().isEmpty()) {
                cfg.setMpAppSecret(body.get("mpAppSecret").toString().trim());
            }
            if (body.get("mpName") != null && !body.get("mpName").toString().trim().isEmpty()) {
                cfg.setMpName(body.get("mpName").toString().trim());
            }
            wechatRepo.save(cfg);
            return Map.of("success", true, "message", "公众号配置已保存");
        } catch (Exception e) {
            log.error("保存公众号配置失败", e);
            return Map.of("success", false, "message", "保存失败: " + e.getMessage());
        }
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<StoreConfig> configs = storeId != null ? configRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        StoreWechatConfig wechat = storeId != null ? wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig()) : new StoreWechatConfig();
        model.addAttribute("configs", configs);
        model.addAttribute("wechat", wechat);
        // 指标卡（2026-12-17 列表页标准块）：口径为本店全量配置项，不受下方「新增配置」表单影响
        Map<String, String> cfg = new HashMap<>();
        for (StoreConfig c : configs) {
            if (c.getConfigKey() != null) cfg.put(c.getConfigKey(), c.getConfigValue());
        }
        String aiFlag = cfg.get("feature_ai_tryon");
        boolean aiOn = aiFlag != null && ("true".equalsIgnoreCase(aiFlag.trim()) || "1".equals(aiFlag.trim())
                || "on".equalsIgnoreCase(aiFlag.trim()) || "yes".equalsIgnoreCase(aiFlag.trim()));
        String tryonOpt = cfg.get("tryon_options");
        boolean tryonCustom = tryonOpt != null && !tryonOpt.trim().isEmpty();
        String idle = cfg.get("kiosk_idle_minutes");
        idle = (idle == null || idle.trim().isEmpty()) ? "5" : idle.trim();
        boolean wxSet = wechat.getMpAppId() != null && !wechat.getMpAppId().trim().isEmpty();
        model.addAttribute("stats", com.lenscabin.common.util.ListStats.of(
                com.lenscabin.common.util.ListStats.stat("配置项", configs.size()),
                com.lenscabin.common.util.ListStats.stat("AI 试戴开关", aiOn ? "已开启" : "已关闭", aiOn ? "ok" : ""),
                com.lenscabin.common.util.ListStats.stat("试戴参数", tryonCustom ? "已自定义" : "默认选项", tryonCustom ? "ok" : ""),
                com.lenscabin.common.util.ListStats.stat("试戴机闲置", idle + " 分钟", "accent"),
                com.lenscabin.common.util.ListStats.stat("公众号", wxSet ? "已配置" : "未配置", wxSet ? "ok" : "warn")
        ));
        model.addAttribute("pageTitle", "工厂店配置");
        return "store-config";
    }

    /** 微信/公众号/小程序/抖音/模板消息配置：整体保存（原 SaaS 平台后台配置迁移到门店后台；公众号/小程序同时写 lc_store_config 供员工绑定/扫码登录使用） */
    @PostMapping("/wechat-save")
    public String saveWechat(@RequestParam(required = false) String mpAppId,
                             @RequestParam(required = false) String mpAppSecret,
                             @RequestParam(required = false) String mpName,
                             @RequestParam(required = false) String miniAppId,
                             @RequestParam(required = false) String miniAppSecret,
                             @RequestParam(required = false) String miniAppName,
                             @RequestParam(required = false) String miniappQrcodeUrl,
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
        c.setMiniAppQrcode(miniappQrcodeUrl);
        c.setTemplateMsgConfig(templateMsgConfig); c.setAutoReplyConfig(autoReplyConfig);
        c.setDouyinAppId(douyinAppId); c.setDouyinAppSecret(douyinAppSecret);
        c.setDouyinAppName(douyinAppName); c.setDouyinAppQrcode(douyinAppQrcode);
        c.setDouyinServerDomain(douyinServerDomain);
        wechatRepo.save(c);
        // 同步写 lc_store_config，保证员工微信绑定/小程序扫码登录等旧功能读取不受影响
        saveConfig(storeId, "mp_app_id", mpAppId);
        saveConfig(storeId, "mp_app_secret", mpAppSecret);
        saveConfig(storeId, "mp_name", mpName);
        saveConfig(storeId, "miniapp_app_id", miniAppId);
        saveConfig(storeId, "miniapp_app_secret", miniAppSecret);
        saveConfig(storeId, "miniapp_qrcode_url", miniappQrcodeUrl);
        ra.addFlashAttribute("success", "微信/公众号/小程序/抖音配置保存成功");
        return "redirect:/merchant/store-config";
    }

    private void saveConfig(Long storeId, String key, String value) {
        StoreConfig cfg = configRepo.findByStoreIdAndConfigKey(storeId, key)
                .orElseGet(() -> {
                    StoreConfig n = new StoreConfig();
                    n.setStoreId(storeId);
                    n.setConfigKey(key);
                    n.setDescription(key);
                    return n;
                });
        cfg.setConfigValue(value);
        configRepo.save(cfg);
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