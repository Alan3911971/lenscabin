package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.util.List;
import java.util.Optional;

/**
 * 微信配置 + 库存管理 Controller
 */
@Controller
@RequestMapping("/admin/store/wechat")
public class StoreWechatController {

    public static final String KEY_TRYON_OPTIONS = "tryon_options";

    private final StoreWechatConfigRepository wechatRepo;
    private final StoreRepository storeRepository;
    private final StoreConfigRepository storeConfigRepo;
    private final ObjectMapper om = new ObjectMapper();

    public StoreWechatController(StoreWechatConfigRepository wechatRepo,
                                 StoreRepository storeRepository,
                                 StoreConfigRepository storeConfigRepo) {
        this.wechatRepo = wechatRepo;
        this.storeRepository = storeRepository;
        this.storeConfigRepo = storeConfigRepo;
    }

    @GetMapping
    public String config(@RequestParam(defaultValue = "1") Long storeId, Model model) {
        StoreWechatConfig config = wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig());
        model.addAttribute("config", config);
        model.addAttribute("stores", storeRepository.findAll());
        model.addAttribute("tryonOptionsJson", readTryonOptions(storeId));
        model.addAttribute("pageTitle", "微信配置");
        return "admin/store/wechat-config";
    }

    /** 试戴参数配置：读取（未配置返回空，前端展示默认值） */
    private String readTryonOptions(Long storeId) {
        Optional<StoreConfig> c = storeConfigRepo.findByStoreIdAndConfigKey(storeId, KEY_TRYON_OPTIONS);
        if (c.isPresent() && c.get().getConfigValue() != null && !c.get().getConfigValue().isBlank()) {
            return c.get().getConfigValue();
        }
        return "";
    }

    /** 试戴参数配置：整体保存（JSON，含性别/年龄段/眼镜类型三组增删改结果） */
    @PostMapping("/tryon-options/save")
    public String saveTryonOptions(@RequestParam Long storeId,
                                   @RequestParam String optionsJson,
                                   RedirectAttributes ra) {
        StoreConfig cfg = storeConfigRepo.findByStoreIdAndConfigKey(storeId, KEY_TRYON_OPTIONS)
                .orElseGet(() -> {
                    StoreConfig n = new StoreConfig();
                    n.setStoreId(storeId);
                    n.setConfigKey(KEY_TRYON_OPTIONS);
                    n.setDescription("试戴参数配置(性别/年龄段/眼镜类型)");
                    return n;
                });
        cfg.setConfigValue(optionsJson);
        storeConfigRepo.save(cfg);
        ra.addFlashAttribute("success", "试戴参数保存成功");
        return "redirect:/admin/store/wechat?storeId=" + storeId;
    }

    @PostMapping("/save")
    public String save(@RequestParam Long storeId,
                       @RequestParam(required = false) String mpAppId,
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
        StoreWechatConfig c = wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig());
        c.setStoreId(storeId); c.setMpAppId(mpAppId); c.setMpAppSecret(mpAppSecret);
        c.setMpName(mpName); c.setMiniAppId(miniAppId); c.setMiniAppSecret(miniAppSecret);
        c.setMiniAppName(miniAppName); c.setTemplateMsgConfig(templateMsgConfig);
        c.setAutoReplyConfig(autoReplyConfig);
        c.setDouyinAppId(douyinAppId); c.setDouyinAppSecret(douyinAppSecret);
        c.setDouyinAppName(douyinAppName); c.setDouyinAppQrcode(douyinAppQrcode);
        c.setDouyinServerDomain(douyinServerDomain);
        wechatRepo.save(c);
        ra.addFlashAttribute("success", "微信/抖音配置保存成功");
        return "redirect:/admin/store/wechat?storeId=" + storeId;
    }
}