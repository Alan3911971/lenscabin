package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.WechatPayService;
import com.lenscabin.merchant.service.AlipayService;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.Map;
import java.util.Optional;

@Controller
@RequestMapping("/merchant/wechat")
public class MerchantWechatController {

    private final StoreWechatConfigRepository wechatRepo;
    private final WechatPayService wechatPayService;
    private final AlipayService alipayService;

    public MerchantWechatController(StoreWechatConfigRepository wechatRepo, @Qualifier("merchantNativePayServiceOld") WechatPayService wechatPayService, AlipayService alipayService) {
        this.wechatRepo = wechatRepo;
        this.wechatPayService = wechatPayService;
        this.alipayService = alipayService;
    }

    @GetMapping({"", "/"})
    public String config(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Optional<StoreWechatConfig> opt = storeId != null ? wechatRepo.findByStoreId(storeId) : Optional.empty();
        model.addAttribute("wc", opt.orElse(null));
        model.addAttribute("pageTitle", "微信配置");
        return "wechat";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam(required = false) String mpAppId,
                       @RequestParam(required = false) String mpAppSecret,
                       @RequestParam(required = false) String mpName,
                       @RequestParam(required = false) String miniAppId,
                       @RequestParam(required = false) String miniAppSecret,
                       @RequestParam(required = false) String payMchId,
                       @RequestParam(required = false) String payApiKey,
                       @RequestParam(required = false) String payApiV3Key,
                       @RequestParam(required = false) String payNotifyUrl,
                       @RequestParam(required = false) String payCertSerialNo,
                       @RequestParam(required = false) String alipayAppId,
                       @RequestParam(required = false) String alipayPrivateKey,
                       @RequestParam(required = false) String alipayPublicKey,
                       @RequestParam(required = false) String alipayNotifyUrl,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        StoreWechatConfig w = id != null ? wechatRepo.findById(id).orElse(new StoreWechatConfig()) : new StoreWechatConfig();
        w.setStoreId(storeId);
        w.setMpAppId(mpAppId);
        w.setMpAppSecret(mpAppSecret);
        w.setMpName(mpName);
        w.setMiniAppId(miniAppId);
        w.setMiniAppSecret(miniAppSecret);
        w.setPayMchId(payMchId);
        w.setPayApiKey(payApiKey);
        w.setPayApiV3Key(payApiV3Key);
        w.setPayNotifyUrl(payNotifyUrl);
        w.setPayCertSerialNo(payCertSerialNo);
        w.setAlipayAppId(alipayAppId);
        w.setAlipayPrivateKey(alipayPrivateKey);
        w.setAlipayPublicKey(alipayPublicKey);
        w.setAlipayNotifyUrl(alipayNotifyUrl);
        wechatRepo.save(w);
        ra.addFlashAttribute("success", "微信配置已保存");
        return "redirect:/merchant/wechat";
    }

    @PostMapping("/pay/qrcode")
    @ResponseBody
    public Map<String, Object> generatePayQrcode(@RequestParam String orderNo,
                                                  @RequestParam String amount,
                                                  @RequestParam(defaultValue = "WECHAT") String platform) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        try {
            StoreWechatConfig config = wechatRepo.findByStoreId(storeId).orElse(null);
            if (config == null || config.getPayMchId() == null || config.getPayApiKey() == null) {
                return Map.of("success", false, "error", "请先在微信配置中设置微信支付商户号和API密钥");
            }
            String codeUrl;
            if ("ALIPAY".equalsIgnoreCase(platform)) {
                codeUrl = alipayService.precreate(orderNo, amount, config);
            } else {
                codeUrl = wechatPayService.nativePay(orderNo, amount, config);
            }
            return Map.of("success", true, "codeUrl", codeUrl);
        } catch (Exception e) {
            return Map.of("success", false, "error", e.getMessage());
        }
    }
}