package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.util.List;

/**
 * 微信配置 + 库存管理 Controller
 */
@Controller
@RequestMapping("/admin/store/wechat")
public class StoreWechatController {

    private final StoreWechatConfigRepository wechatRepo;
    private final StoreRepository storeRepository;

    public StoreWechatController(StoreWechatConfigRepository wechatRepo,
                                 StoreRepository storeRepository) {
        this.wechatRepo = wechatRepo;
        this.storeRepository = storeRepository;
    }

    @GetMapping
    public String config(@RequestParam(defaultValue = "1") Long storeId, Model model) {
        StoreWechatConfig config = wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig());
        model.addAttribute("config", config);
        model.addAttribute("stores", storeRepository.findAll());
        model.addAttribute("pageTitle", "微信配置");
        return "admin/store/wechat-config";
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
                       RedirectAttributes ra) {
        StoreWechatConfig c = wechatRepo.findByStoreId(storeId).orElse(new StoreWechatConfig());
        c.setStoreId(storeId); c.setMpAppId(mpAppId); c.setMpAppSecret(mpAppSecret);
        c.setMpName(mpName); c.setMiniAppId(miniAppId); c.setMiniAppSecret(miniAppSecret);
        c.setMiniAppName(miniAppName); c.setTemplateMsgConfig(templateMsgConfig);
        c.setAutoReplyConfig(autoReplyConfig);
        wechatRepo.save(c);
        ra.addFlashAttribute("success", "微信配置保存成功");
        return "redirect:/admin/store/wechat?storeId=" + storeId;
    }
}