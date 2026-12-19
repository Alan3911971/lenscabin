package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 秒杀订单 */
@Controller
@RequestMapping("/merchant")
public class MerchantFlashSaleOrderController {

    private final SpectacleOrderRepository orderRepo;

    public MerchantFlashSaleOrderController(SpectacleOrderRepository orderRepo) {
        this.orderRepo = orderRepo;
    }

    // @GetMapping("/flash-sale-orders") -- removed: merged into /orders unified page
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String channelType,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String startDate,
                       @RequestParam(required = false) String endDate,
                       @RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "10") int size,
                       Model model) {
        Long siteId = MerchantSessionUtils.currentSiteId();
        List<SpectacleOrder> list = orderRepo.findAll().stream()
                .filter(o -> "FLASH_SALE".equals(o.getMarketingType()))
                .filter(o -> siteId == null || Objects.equals(siteId, o.getStoreId()))
                .collect(Collectors.toList());

        // 指标卡统计口径（2026-12-17 列表页标准块）：在下面筛选之前取全量秒杀订单，
        // 否则用户一筛选指标卡数字就跟着变小，会被当成数据丢了。
        long totalCount = list.size();
        long paidCount = list.stream().filter(o -> "PAID".equals(o.getStatus())).count();
        long completedCount = list.stream().filter(o -> "COMPLETED".equals(o.getStatus())).count();
        BigDecimal salesAmount = list.stream()
                .map(SpectacleOrder::getActualPayAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        BigDecimal discountAmount = list.stream()
                .map(SpectacleOrder::getDiscountAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (status != null && !status.isEmpty()) list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        if (channelType != null && !channelType.isEmpty()) list = list.stream().filter(o -> channelType.equals(o.getChannelType())).collect(Collectors.toList());
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o ->
                    (o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)) ||
                            (o.getConsumerName() != null && o.getConsumerName().toLowerCase().contains(kw)) ||
                            (o.getMarketingName() != null && o.getMarketingName().toLowerCase().contains(kw))
            ).collect(Collectors.toList());
        }
        if (startDate != null && !startDate.isEmpty()) {
            LocalDateTime s = LocalDateTime.parse(startDate + "T00:00:00");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isBefore(s)).collect(Collectors.toList());
        }
        if (endDate != null && !endDate.isEmpty()) {
            LocalDateTime e = LocalDateTime.parse(endDate + "T23:59:59");
            list = list.stream().filter(o -> o.getCreatedAt() != null && !o.getCreatedAt().isAfter(e)).collect(Collectors.toList());
        }

        int total = list.size();
        int startIdx = (page - 1) * size;
        List<SpectacleOrder> pageList = startIdx >= total ? Collections.emptyList() : list.subList(startIdx, Math.min(startIdx + size, total));

        model.addAttribute("orders", pageList);
        model.addAttribute("total", total);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("pages", (int) Math.ceil((double) total / size));
        model.addAttribute("status", status);
        model.addAttribute("channelType", channelType);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("秒杀订单", totalCount),
                ListStats.stat("已支付", paidCount, "ok"),
                ListStats.stat("已完成", completedCount, "accent"),
                ListStats.stat("成交总额", "¥" + salesAmount, "accent"),
                ListStats.stat("优惠金额", "¥" + discountAmount, "warn")
        ));
        model.addAttribute("pageTitle", "秒杀订单");
        return "flash-sale-orders";
    }
}
