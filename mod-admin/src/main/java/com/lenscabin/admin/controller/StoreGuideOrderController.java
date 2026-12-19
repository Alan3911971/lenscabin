package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.LensProduct;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.LensProductRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.saas.service.AiOrderService;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 门店后台 — 导购订单（2026-08-06 reasonix 接线孤儿模板）
 */
@Controller
@RequestMapping("/admin/store/guide-order")
public class StoreGuideOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final GuideProfileRepository guideRepo;
    private final MerchantProductRepository frameRepo;
    private final LensProductRepository lensRepo;
    private final AiOrderService aiOrderService;

    public StoreGuideOrderController(SpectacleOrderRepository orderRepo,
                                     GuideProfileRepository guideRepo,
                                     MerchantProductRepository frameRepo,
                                     LensProductRepository lensRepo,
                                     AiOrderService aiOrderService) {
        this.orderRepo = orderRepo;
        this.guideRepo = guideRepo;
        this.frameRepo = frameRepo;
        this.lensRepo = lensRepo;
        this.aiOrderService = aiOrderService;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) Long guideId,
                       @RequestParam(required = false) String source, Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        // 指标卡口径：全量数据（不受来源 / 导购筛选影响）
        List<SpectacleOrder> allOrders = orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        BigDecimal allAmount = BigDecimal.ZERO;
        int tryonConvert = 0;
        for (SpectacleOrder o : allOrders) {
            if (o.getTotalAmount() != null) allAmount = allAmount.add(o.getTotalAmount());
            if ("TRYON_CONVERT".equals(o.getOrderSource())) tryonConvert++;
        }
        allAmount = allAmount.setScale(2, java.math.RoundingMode.HALF_UP);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("订单数", allOrders.size()),
                ListStats.stat("订单金额合计", "¥" + allAmount, "ok"),
                ListStats.stat("试戴转化", tryonConvert, "accent"),
                ListStats.stat("直接到店", allOrders.size() - tryonConvert)
        ));

        List<SpectacleOrder> orders = guideId != null
                ? orderRepo.findByGuideIdOrderByCreatedAtDesc(guideId)
                : orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        if (source != null && !source.isBlank()) {
            List<SpectacleOrder> filtered = new java.util.ArrayList<>();
            for (SpectacleOrder o : orders) {
                if (source.equals(o.getOrderSource())) filtered.add(o);
            }
            orders = filtered;
        }
        model.addAttribute("orders", orders);
        model.addAttribute("guides", guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        model.addAttribute("currentGuideId", guideId);
        model.addAttribute("currentSource", source);
        model.addAttribute("pageTitle", "导购订单");
        return "admin/store/guide-order/list";
    }

    @GetMapping("/create")
    public String create(Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        Long factoryId = SessionUtils.currentFactoryId();
        model.addAttribute("guides", guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        model.addAttribute("frames", frameRepo.findByFactoryIdAndStatus(
                factoryId != null ? factoryId : 1L, "ACTIVE"));
        model.addAttribute("lenses", lensRepo.findByFactoryId(factoryId));
        model.addAttribute("pageTitle", "手动开单");
        return "admin/store/guide-order/create";
    }

    @PostMapping("/save")
    public String save(@RequestParam Long guideId,
                       @RequestParam(required = false) String orderSource,
                       @RequestParam String consumerName,
                       @RequestParam String consumerPhone,
                       @RequestParam(required = false) Long frameId,
                       @RequestParam(required = false) Long lensId,
                       RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        SpectacleOrder o = new SpectacleOrder();
        o.setStoreId(storeId);
        o.setGuideId(guideId);
        o.setStaffId(SessionUtils.currentUserId());
        o.setStaffName(SessionUtils.currentUsername());
        o.setOrderNo(genOrderNo());
        o.setConsumerName(consumerName);
        o.setConsumerPhone(consumerPhone);
        o.setOrderSource("TRYON_CONVERT".equals(orderSource) ? "TRYON_CONVERT" : "WALK_IN");
        o.setChannelType("STORE");
        o.setStatus("PAID");
        o.setPayTime(LocalDateTime.now());
        BigDecimal total = BigDecimal.ZERO;
        if (frameId != null) {
            MerchantProduct f = frameRepo.findById(frameId).orElse(null);
            if (f != null) {
                o.setFrameId(f.getId());
                o.setFrameName(f.getName());
                o.setFramePrice(f.getRetailPrice());
                if (f.getRetailPrice() != null) total = total.add(f.getRetailPrice());
            }
        }
        if (lensId != null) {
            LensProduct l = lensRepo.findById(lensId).orElse(null);
            if (l != null) {
                o.setLensId(l.getId());
                o.setLensName(l.getName());
                o.setLensPrice(l.getRetailPrice());
                if (l.getRetailPrice() != null) total = total.add(l.getRetailPrice());
            }
        }
        o.setTotalAmount(total);
        o.setActualPayAmount(total);
        orderRepo.save(o);
        ra.addFlashAttribute("success", "开单成功：" + o.getOrderNo() + "，金额 ¥" + total);
        return "redirect:/admin/store/guide-order/";
    }

    @GetMapping("/detail/{id}")
    public String detail(@PathVariable Long id, Model model) {
        SpectacleOrder o = orderRepo.findById(id).orElse(null);
        model.addAttribute("order", o);
        String guideName = "";
        if (o != null && o.getGuideId() != null) {
            guideName = guideRepo.findById(o.getGuideId()).map(g -> "导购" + g.getId()).orElse("");
        }
        model.addAttribute("guideName", guideName);
        model.addAttribute("pageTitle", "导购订单详情");
        return "admin/store/guide-order/detail";
    }

    @PostMapping("/update-status/{id}")
    public String updateStatus(@PathVariable Long id, @RequestParam String status, RedirectAttributes ra) {
        orderRepo.findById(id).ifPresent(o -> {
            o.setStatus(status);
            if ("COMPLETED".equals(status)) {
                o.setSubmittedAt(LocalDateTime.now());
            }
            orderRepo.save(o);
        });
        ra.addFlashAttribute("success", "状态已更新");
        return "redirect:/admin/store/guide-order/detail/" + id;
    }

    @GetMapping("/ai-chat")
    public String aiChat(@RequestParam(required = false) Long guideId, Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        model.addAttribute("guides", guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId));
        model.addAttribute("session", guideId != null ? aiOrderService.getSession(guideId) : null);
        model.addAttribute("pageTitle", "AI 智能开单");
        return "admin/store/guide-order/ai-chat";
    }

    @PostMapping("/ai-confirm")
    @ResponseBody
    public Map<String, Object> aiConfirm(@RequestParam Long guideId, @RequestParam String input) {
        AiOrderService.AiOrderSession s = aiOrderService.confirm(guideId, input);
        Map<String, Object> m = new HashMap<>();
        m.put("ok", s != null);
        if (s != null) {
            m.put("step", s.step);
            m.put("frameName", s.frameName);
            m.put("lensName", s.lensName);
            m.put("framePrice", s.framePrice);
            m.put("lensPrice", s.lensPrice);
            m.put("messages", s.messages);
        }
        return m;
    }

    @PostMapping("/ai-submit")
    public String aiSubmit(@RequestParam Long guideId, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        SpectacleOrder o = aiOrderService.submitOrder(guideId, storeId);
        ra.addFlashAttribute("success", "AI 开单成功：" + (o != null ? o.getOrderNo() : "-"));
        return "redirect:/admin/store/guide-order/";
    }

    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}
