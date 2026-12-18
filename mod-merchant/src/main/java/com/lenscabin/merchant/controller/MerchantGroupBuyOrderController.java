package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 拼团订单 */
@Controller
@RequestMapping("/merchant")
public class MerchantGroupBuyOrderController {

    private final SpectacleOrderRepository orderRepo;

    public MerchantGroupBuyOrderController(SpectacleOrderRepository orderRepo) {
        this.orderRepo = orderRepo;
    }

    // @GetMapping("/group-buy-orders") -- removed: merged into /orders unified page
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String groupStatus,
                       @RequestParam(required = false) String channelType,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String startDate,
                       @RequestParam(required = false) String endDate,
                       @RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "10") int size,
                       Model model) {
        Long siteId = MerchantSessionUtils.currentSiteId();
        List<SpectacleOrder> list = orderRepo.findAll().stream()
                .filter(o -> "GROUP_BUY".equals(o.getMarketingType()))
                .filter(o -> siteId == null || Objects.equals(siteId, o.getStoreId()))
                .collect(Collectors.toList());

        // 指标卡统计口径（2026-12-17 列表页标准块）：在下面筛选之前取全量拼团订单，
        // 否则用户一筛选指标卡数字就跟着变小，会被当成数据丢了。
        long totalCount = list.size();
        long pendingCount = list.stream().filter(o -> "PENDING".equals(o.getGroupStatus())).count();
        long successCount = list.stream().filter(o -> "SUCCESS".equals(o.getGroupStatus())).count();
        long failedCount = list.stream().filter(o -> "FAILED".equals(o.getGroupStatus())).count();
        BigDecimal salesAmount = list.stream()
                .map(SpectacleOrder::getActualPayAmount).filter(Objects::nonNull)
                .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (status != null && !status.isEmpty()) list = list.stream().filter(o -> status.equals(o.getStatus())).collect(Collectors.toList());
        if (groupStatus != null && !groupStatus.isEmpty()) list = list.stream().filter(o -> groupStatus.equals(o.getGroupStatus())).collect(Collectors.toList());
        if (channelType != null && !channelType.isEmpty()) list = list.stream().filter(o -> channelType.equals(o.getChannelType())).collect(Collectors.toList());
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(o ->
                    (o.getOrderNo() != null && o.getOrderNo().toLowerCase().contains(kw)) ||
                            (o.getConsumerName() != null && o.getConsumerName().toLowerCase().contains(kw)) ||
                            (o.getConsumerPhone() != null && o.getConsumerPhone().contains(kw)) ||
                            (o.getMarketingCode() != null && o.getMarketingCode().toLowerCase().contains(kw))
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
        model.addAttribute("groupStatus", groupStatus);
        model.addAttribute("channelType", channelType);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("拼团订单", totalCount),
                ListStats.stat("拼团中", pendingCount, "warn"),
                ListStats.stat("已成团", successCount, "ok"),
                ListStats.stat("成团失败", failedCount, "danger"),
                ListStats.stat("成交总额", "¥" + salesAmount, "accent")
        ));
        model.addAttribute("pageTitle", "拼团订单");
        return "group-buy-orders";
    }
}
