package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.entity.StoreStaffWxBinding;
import com.lenscabin.common.entity.StoreWechatConfig;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.common.repository.StoreStaffWxBindingRepository;
import com.lenscabin.common.repository.StoreWechatConfigRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.lenscabin.merchant.service.AiAutomationQueryService;
import com.lenscabin.merchant.service.MerchantWxMpService;
import jakarta.servlet.http.HttpSession;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;

/**
 * 员工微信绑定管理（数字员工中心 / 门店后台）
 */
@Controller
@RequestMapping("/merchant")
public class MerchantWxBindController {
    private static final Logger log = LoggerFactory.getLogger(MerchantWxBindController.class);

    private final StoreStaffWxBindingRepository bindingRepo;
    private final StoreStaffRepository staffRepo;
    private final StoreWechatConfigRepository wechatConfigRepo;
    private final MerchantWxMpService wxMpService;
    private final AiAutomationQueryService queryService;

    public MerchantWxBindController(StoreStaffWxBindingRepository bindingRepo,
                                    StoreStaffRepository staffRepo,
                                    StoreWechatConfigRepository wechatConfigRepo,
                                    MerchantWxMpService wxMpService,
                                    AiAutomationQueryService queryService) {
        this.bindingRepo = bindingRepo;
        this.staffRepo = staffRepo;
        this.wechatConfigRepo = wechatConfigRepo;
        this.wxMpService = wxMpService;
        this.queryService = queryService;
    }

    /** 绑定管理页面 */
    @GetMapping("/wx-binding")
    public String page(HttpSession session, Model model) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L——尤其解绑处 1L==1L 恒通过归属校验，
           等于谁都能解绑 1 号店员工的微信；保存配置处会把 AppSecret 覆盖到 1 号店名下。
           改走权威规则 AiAutomationQueryService#resolvePcStore，绝不回落默认店。 */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        model.addAttribute("storeId", storeId);

        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        boolean mpReady = cfg != null && cfg.getMpAppId() != null && !cfg.getMpAppId().isEmpty()
                && cfg.getMpAppSecret() != null && !cfg.getMpAppSecret().isEmpty();
        model.addAttribute("mpReady", mpReady);
        model.addAttribute("mpName", cfg != null ? cfg.getMpName() : null);
        model.addAttribute("mpAppId", cfg != null ? cfg.getMpAppId() : null);
        model.addAttribute("callbackUrl", "https://sj.lenscabin.com/merchant/api/wx/callback?storeId=" + storeId);
        return "wx-binding";
    }

    /** 绑定列表（API） */
    @GetMapping("/api/wx/bindings")
    @ResponseBody
    public Map<String, Object> bindings(HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L——尤其解绑处 1L==1L 恒通过归属校验，
           等于谁都能解绑 1 号店员工的微信；保存配置处会把 AppSecret 覆盖到 1 号店名下。
           改走权威规则 AiAutomationQueryService#resolvePcStore，绝不回落默认店。 */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        List<Map<String, Object>> list = new ArrayList<>();
        for (StoreStaffWxBinding b : bindingRepo.findByStoreIdOrderByCreatedAtDesc(storeId)) {
            // Agent 团队绑定（wx_appid=TEAM:xxx）不属于公众号绑定，不在此页展示
            if (b.getWxAppid() != null && b.getWxAppid().startsWith("TEAM:")) continue;
            Map<String, Object> m = new HashMap<>();
            m.put("id", b.getId());
            m.put("staffId", b.getStaffId());
            m.put("openid", maskOpenid(b.getOpenid()));
            m.put("status", b.getStatus());
            m.put("bindAt", b.getBindAt());
            m.put("unbindAt", b.getUnbindAt());
            m.put("staffName", staffRepo.findById(b.getStaffId())
                    .map(s -> s.getRealName() != null ? s.getRealName() : s.getUsername()).orElse("?"));
            m.put("staffPhone", staffRepo.findById(b.getStaffId()).map(StoreStaff::getPhone).orElse(""));
            list.add(m);
        }
        return Map.of("success", true, "list", list);
    }

    /** 解绑 */
    @PostMapping("/api/wx/unbind")
    @ResponseBody
    public Map<String, Object> unbind(@RequestBody Map<String, Object> body, HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L——尤其解绑处 1L==1L 恒通过归属校验，
           等于谁都能解绑 1 号店员工的微信；保存配置处会把 AppSecret 覆盖到 1 号店名下。
           改走权威规则 AiAutomationQueryService#resolvePcStore，绝不回落默认店。 */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        try {
            Long id = Long.valueOf(body.get("id").toString());
            StoreStaffWxBinding b = bindingRepo.findById(id).orElse(null);
            if (b == null || !storeId.equals(b.getStoreId())) {
                return Map.of("success", false, "message", "绑定记录不存在");
            }
            b.setStatus("UNBOUND");
            b.setUnbindAt(LocalDateTime.now());
            bindingRepo.save(b);
            return Map.of("success", true, "message", "已解除绑定");
        } catch (Exception e) {
            return Map.of("success", false, "message", "解绑失败: " + e.getMessage());
        }
    }

    /** 公众号配置状态（供页面提示） */
    @GetMapping("/api/wx/mp-status")
    @ResponseBody
    public Map<String, Object> mpStatus(HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L——尤其解绑处 1L==1L 恒通过归属校验，
           等于谁都能解绑 1 号店员工的微信；保存配置处会把 AppSecret 覆盖到 1 号店名下。
           改走权威规则 AiAutomationQueryService#resolvePcStore，绝不回落默认店。 */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
        boolean ready = cfg != null && cfg.getMpAppId() != null && !cfg.getMpAppId().isEmpty()
                && cfg.getMpAppSecret() != null && !cfg.getMpAppSecret().isEmpty();
        Map<String, Object> m = new HashMap<>();
        m.put("success", true);
        m.put("ready", ready);
        m.put("mpAppId", cfg != null ? cfg.getMpAppId() : null);
        m.put("mpName", cfg != null ? cfg.getMpName() : null);
        m.put("needSecret", cfg != null && (cfg.getMpAppSecret() == null || cfg.getMpAppSecret().isEmpty()));
        m.put("callbackUrl", "https://sj.lenscabin.com/merchant/api/wx/callback?storeId=" + storeId);
        return m;
    }

    /** 保存公众号配置（AppSecret/公众号名称）—— 工厂店配置页调用 */
    @PostMapping("/api/wx/config")
    @ResponseBody
    public Map<String, Object> saveConfig(@RequestBody Map<String, Object> body, HttpSession session) {
        /* 2026-11-13-05 同族收口：原实现缺归属时静默回落 1L——尤其解绑处 1L==1L 恒通过归属校验，
           等于谁都能解绑 1 号店员工的微信；保存配置处会把 AppSecret 覆盖到 1 号店名下。
           改走权威规则 AiAutomationQueryService#resolvePcStore，绝不回落默认店。 */
        Long storeId = queryService.resolvePcStore((Long) session.getAttribute("storeId"),
                (Long) session.getAttribute("factoryId"), MerchantSessionUtils.currentRole());
        try {
            StoreWechatConfig cfg = wechatConfigRepo.findByStoreId(storeId).orElse(null);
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
            wechatConfigRepo.save(cfg);
            return Map.of("success", true, "message", "公众号配置已保存");
        } catch (Exception e) {
            log.error("保存公众号配置失败", e);
            return Map.of("success", false, "message", "保存失败: " + e.getMessage());
        }
    }

    private String maskOpenid(String openid) {
        if (openid == null || openid.length() < 8) return openid;
        return openid.substring(0, 6) + "****" + openid.substring(openid.length() - 4);
    }
}
