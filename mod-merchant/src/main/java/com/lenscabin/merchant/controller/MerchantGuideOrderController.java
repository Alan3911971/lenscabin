package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GuideProfile;
import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.entity.StoreStaff;
import com.lenscabin.common.repository.GuideProfileRepository;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.repository.StoreStaffRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ThreadLocalRandom;

/** 门店后台 — 导购订单 */
@Controller
@RequestMapping("/merchant/guide-orders")
public class MerchantGuideOrderController {

    private final SpectacleOrderRepository orderRepo;
    private final GuideProfileRepository guideRepo;
    private final StoreStaffRepository staffRepo;

    public MerchantGuideOrderController(SpectacleOrderRepository orderRepo,
                                        GuideProfileRepository guideRepo,
                                        StoreStaffRepository staffRepo) {
        this.orderRepo = orderRepo;
        this.guideRepo = guideRepo;
        this.staffRepo = staffRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) Long guideId, Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<SpectacleOrder> orders = guideId != null
                ? orderRepo.findByGuideIdOrderByCreatedAtDesc(guideId)
                : orderRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("orders", orders);
        List<GuideProfile> guides = guideRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        model.addAttribute("guides", guides);
        Map<Long, String> guideNames = new HashMap<>();
        for (GuideProfile g : guides) {
            if (g.getStaffId() != null) {
                staffRepo.findById(g.getStaffId()).ifPresent(st -> guideNames.put(g.getId(), st.getRealName()));
            }
        }
        model.addAttribute("guideNames", guideNames);
        model.addAttribute("currentGuideId", guideId);
        model.addAttribute("pageTitle", "导购订单");
        return "guide-orders";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long guideId,
                       @RequestParam String consumerName,
                       @RequestParam String consumerPhone,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        SpectacleOrder o = new SpectacleOrder();
        o.setStoreId(storeId);
        o.setGuideId(guideId);
        o.setStaffId(MerchantSessionUtils.currentUserId());
        o.setStaffName(MerchantSessionUtils.currentUsername());
        o.setOrderNo(genOrderNo());
        o.setConsumerName(consumerName);
        o.setConsumerPhone(consumerPhone);
        o.setOrderSource("WALK_IN");
        o.setChannelType("STORE");
        o.setStatus("PENDING");
        o.setTotalAmount(BigDecimal.ZERO);
        orderRepo.save(o);
        ra.addFlashAttribute("success", "导购订单已创建：" + o.getOrderNo());
        return "redirect:/merchant/guide-orders";
    }

    private String genOrderNo() {
        return "GO" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMddHHmmss"))
                + String.format("%04d", ThreadLocalRandom.current().nextInt(10000));
    }
}
