package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.entity.CouponRecord;
import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.entity.GroupBuy;
import com.lenscabin.common.entity.GroupBuyInstance;
import com.lenscabin.common.repository.CouponRecordRepository;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.common.repository.GroupBuyInstanceRepository;
import com.lenscabin.common.repository.GroupBuyRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.math.BigDecimal;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/** 商家后台 - 营销中心概览（数据看板） */
@Controller
@RequestMapping("/merchant/marketing")
public class MerchantMarketingDashboardController {

    private final FlashSaleRepository saleRepo;
    private final GroupBuyRepository groupRepo;
    private final GroupBuyInstanceRepository instanceRepo;
    private final CouponRepository couponRepo;
    private final CouponRecordRepository couponRecordRepo;
    private final FirstOrderDiscountRepository firstOrderRepo;
    private final com.fasterxml.jackson.databind.ObjectMapper objectMapper;

    public MerchantMarketingDashboardController(FlashSaleRepository saleRepo,
                                                GroupBuyRepository groupRepo,
                                                GroupBuyInstanceRepository instanceRepo,
                                                CouponRepository couponRepo,
                                                CouponRecordRepository couponRecordRepo,
                                                FirstOrderDiscountRepository firstOrderRepo,
                                                com.fasterxml.jackson.databind.ObjectMapper objectMapper) {
        this.saleRepo = saleRepo;
        this.groupRepo = groupRepo;
        this.instanceRepo = instanceRepo;
        this.couponRepo = couponRepo;
        this.couponRecordRepo = couponRecordRepo;
        this.firstOrderRepo = firstOrderRepo;
        this.objectMapper = objectMapper;
    }

    @GetMapping({"", "/", "/dashboard"})
    public String dashboard(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FlashSale> sales = storeId != null ? saleRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<GroupBuy> groups = storeId != null ? groupRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<GroupBuyInstance> instances = storeId != null ? instanceRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<Coupon> coupons = storeId != null ? couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        List<CouponRecord> records = storeId != null ? couponRecordRepo.findByStoreIdOrderByClaimedAtDesc(storeId) : List.of();

        // ---- 秒杀统计 ----
        long flashActive = sales.stream().filter(s -> "ACTIVE".equals(s.getStatus())).count();
        long flashTotal = sales.size();
        long flashSold = sales.stream().mapToLong(FlashSale::getSoldStock).sum();
        BigDecimal flashGmv = sales.stream()
                .filter(s -> s.getSeckillPrice() != null)
                .map(s -> s.getSeckillPrice().multiply(BigDecimal.valueOf(s.getSoldStock())))
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // ---- 拼团统计 ----
        long groupActive = groups.stream().filter(g -> "ACTIVE".equals(g.getStatus())).count();
        long groupTotal = groups.size();
        long groupFormed = groups.stream().mapToLong(GroupBuy::getFormedGroups).sum();
        long groupOrders = groups.stream().mapToLong(GroupBuy::getOrderCount).sum();
        BigDecimal groupGmv = groups.stream()
                .filter(g -> g.getSaleAmount() != null)
                .map(GroupBuy::getSaleAmount)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        // ---- 拼团实例（进行中/已成团） ----
        long instancePending = instances.stream().filter(i -> "PENDING".equals(i.getStatus())).count();
        long instanceFull = instances.stream().filter(i -> "FULL".equals(i.getStatus())).count();
        long instanceCompleted = instances.stream().filter(i -> "COMPLETED".equals(i.getStatus())).count();
        List<GroupBuyInstance> pendingTop = instances.stream()
                .filter(i -> "PENDING".equals(i.getStatus()))
                .limit(5).collect(Collectors.toList());

        // ---- 优惠券统计 ----
        long couponActive = coupons.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        long couponTotal = coupons.size();
        long couponIssued = coupons.stream().mapToLong(Coupon::getIssuedQuantity).sum();
        long couponUsed = coupons.stream().mapToLong(Coupon::getUsedQuantity).sum();
        long recordUsed = records.stream().filter(r -> "USED".equals(r.getStatus())).count();
        long recordAvailable = records.stream().filter(r -> "AVAILABLE".equals(r.getStatus())).count();

        // ---- 状态分布 ----
        model.addAttribute("flashStatusMap", statusMap(sales.stream().map(FlashSale::getStatus).collect(Collectors.toList())));
        model.addAttribute("groupStatusMap", statusMap(groups.stream().map(GroupBuy::getStatus).collect(Collectors.toList())));
        model.addAttribute("couponStatusMap", statusMap(coupons.stream().map(Coupon::getStatus).collect(Collectors.toList())));

        // ---- 近期活动 ----
        model.addAttribute("recentSales", sales.stream().limit(5).collect(Collectors.toList()));
        model.addAttribute("recentGroups", groups.stream().limit(5).collect(Collectors.toList()));

        // ---- 概览卡片 ----
        model.addAttribute("flashTotal", flashTotal);
        model.addAttribute("flashActive", flashActive);
        model.addAttribute("flashSold", flashSold);
        model.addAttribute("flashGmv", flashGmv);
        model.addAttribute("groupTotal", groupTotal);
        model.addAttribute("groupActive", groupActive);
        model.addAttribute("groupFormed", groupFormed);
        model.addAttribute("groupOrders", groupOrders);
        model.addAttribute("groupGmv", groupGmv);
        model.addAttribute("instancePending", instancePending);
        model.addAttribute("instanceFull", instanceFull);
        model.addAttribute("instanceCompleted", instanceCompleted);
        model.addAttribute("pendingTop", pendingTop);
        model.addAttribute("couponTotal", couponTotal);
        model.addAttribute("couponActive", couponActive);
        model.addAttribute("couponIssued", couponIssued);
        model.addAttribute("couponUsed", couponUsed);
        model.addAttribute("recordUsed", recordUsed);
        model.addAttribute("recordAvailable", recordAvailable);

        // ---- 首单优惠（新用户首单自动打折 + 小程序首页公告） ----
        FirstOrderDiscount firstOrder = storeId != null
                ? firstOrderRepo.findFirstByStoreId(storeId).orElse(null) : null;
        model.addAttribute("firstOrderActive", MerchantMarketingFirstOrderController.isActive(firstOrder));
        model.addAttribute("firstOrderRate",
                firstOrder != null && firstOrder.getDiscountRate() != null ? firstOrder.getDiscountRate() : new BigDecimal("0.80"));
        model.addAttribute("pageTitle", "营销概览");

        // ★ v9 工作台：把统计与近期列表序列化成一个 JSON 块注入页面，
        //   避免模板里写大量 th:text 表达式；口径与上面的 model 属性完全一致。
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("flashTotal", flashTotal);
        payload.put("flashActive", flashActive);
        payload.put("flashSold", flashSold);
        payload.put("flashGmv", flashGmv);
        payload.put("flashStatusMap", statusMap(sales.stream().map(FlashSale::getStatus).collect(Collectors.toList())));
        payload.put("groupTotal", groupTotal);
        payload.put("groupActive", groupActive);
        payload.put("groupFormed", groupFormed);
        payload.put("groupOrders", groupOrders);
        payload.put("groupGmv", groupGmv);
        payload.put("groupStatusMap", statusMap(groups.stream().map(GroupBuy::getStatus).collect(Collectors.toList())));
        payload.put("instancePending", instancePending);
        payload.put("instanceFull", instanceFull);
        payload.put("instanceCompleted", instanceCompleted);
        payload.put("couponTotal", couponTotal);
        payload.put("couponActive", couponActive);
        payload.put("couponIssued", couponIssued);
        payload.put("couponUsed", couponUsed);
        payload.put("recordUsed", recordUsed);
        payload.put("recordAvailable", recordAvailable);
        payload.put("firstOrderActive", MerchantMarketingFirstOrderController.isActive(firstOrder));
        payload.put("firstOrderRate", firstOrder != null && firstOrder.getDiscountRate() != null
                ? firstOrder.getDiscountRate() : new BigDecimal("0.80"));
        payload.put("recentSales", sales.stream().limit(5).map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("productName", s.getProductName());
            m.put("seckillPrice", s.getSeckillPrice());
            m.put("totalStock", s.getTotalStock());
            m.put("soldStock", s.getSoldStock());
            m.put("status", s.getStatus());
            return m;
        }).collect(Collectors.toList()));
        payload.put("recentGroups", groups.stream().limit(5).map(g -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("productName", g.getProductName());
            m.put("groupPrice", g.getGroupPrice());
            m.put("groupSize", g.getGroupSize());
            m.put("formedGroups", g.getFormedGroups());
            m.put("status", g.getStatus());
            return m;
        }).collect(Collectors.toList()));
        payload.put("pendingTop", pendingTop.stream().limit(6).map(i -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("groupNo", i.getGroupNo());
            m.put("currentCount", i.getCurrentCount());
            m.put("targetCount", i.getTargetCount());
            return m;
        }).collect(Collectors.toList()));
        try {
            model.addAttribute("mkPayloadJson", objectMapper.writeValueAsString(payload));
        } catch (Exception e) {
            model.addAttribute("mkPayloadJson", "{}");
        }
        return "marketing/dashboard";
    }

    /** 按状态统计数量（DRAFT/ACTIVE/ENDED/CANCELLED 保序） */
    private Map<String, Long> statusMap(List<String> statuses) {
        Map<String, Long> m = new LinkedHashMap<>();
        for (String k : new String[]{"DRAFT", "ACTIVE", "ENDED", "CANCELLED"}) {
            m.put(k, statuses.stream().filter(k::equals).count());
        }
        return m;
    }
}
