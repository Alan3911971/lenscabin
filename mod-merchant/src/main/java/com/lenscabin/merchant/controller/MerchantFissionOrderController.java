package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SpectacleOrder;
import com.lenscabin.common.repository.SpectacleOrderRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.persistence.criteria.Predicate;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 裂变订单 */
@Controller
@RequestMapping("/merchant")
public class MerchantFissionOrderController {

    private final SpectacleOrderRepository orderRepo;

    public MerchantFissionOrderController(SpectacleOrderRepository orderRepo) {
        this.orderRepo = orderRepo;
    }

    @GetMapping("/fission-orders")
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String fissionLevel,
                       @RequestParam(required = false) String channelType,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String startDate,
                       @RequestParam(required = false) String endDate,
                       @RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "10") int size,
                       Model model) {
        Long siteId = MerchantSessionUtils.currentSiteId();

        // ---- 2026-11-09 改真分页 ----
        // 原来第一行是 orderRepo.findAll() —— 把**全表订单**（不分门店、不分营销类型）
        // 拉进内存再 filter 出 FISSION 单，最后 subList 切片。订单表是全库最大的一张表，
        // 这等于每次打开裂变订单页都要把整张表读一遍（还是实体级加载）。
        // 现在 marketingType=FISSION / 门店 / 各筛选全部下推 SQL，只取当前页。
        final String fStatus = (status != null && !status.isEmpty()) ? status : null;
        final String fLevel = (fissionLevel != null && !fissionLevel.isEmpty()) ? fissionLevel : null;
        final String fChannel = (channelType != null && !channelType.isEmpty()) ? channelType : null;
        final String fKw = (keyword != null && !keyword.isEmpty()) ? keyword.trim().toLowerCase() : null;
        final LocalDateTime fStart = (startDate != null && !startDate.isEmpty())
                ? LocalDateTime.parse(startDate + "T00:00:00") : null;
        final LocalDateTime fEnd = (endDate != null && !endDate.isEmpty())
                ? LocalDateTime.parse(endDate + "T23:59:59") : null;

        Specification<SpectacleOrder> spec = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            conds.add(cb.equal(root.get("marketingType"), "FISSION"));
            if (siteId != null) conds.add(cb.equal(root.get("storeId"), siteId));
            if (fStatus != null) conds.add(cb.equal(root.get("status"), fStatus));
            if (fLevel != null) conds.add(cb.equal(root.get("fissionLevel"), fLevel));
            if (fChannel != null) conds.add(cb.equal(root.get("channelType"), fChannel));
            if (fStart != null) conds.add(cb.greaterThanOrEqualTo(root.get("createdAt"), fStart));
            if (fEnd != null) conds.add(cb.lessThanOrEqualTo(root.get("createdAt"), fEnd));
            if (fKw != null) {
                // 原实现是 toLowerCase().contains()，用 LOWER(col) LIKE 显式复刻（不依赖表 collation）；
                // % _ 必须转义，否则搜「_」会变成通配符。
                String like = "%" + fKw.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_") + "%";
                conds.add(cb.or(
                        cb.like(cb.lower(root.get("orderNo").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("consumerName").as(String.class)), like, '\\'),
                        cb.like(cb.lower(root.get("marketingName").as(String.class)), like, '\\')));
            }
            return cb.and(conds.toArray(new Predicate[0]));
        };

        int sz = size <= 0 ? 10 : Math.min(size, 200);
        int pg = Math.max(1, page);
        // 原 findAll() 根本没有排序，翻页顺序本来就不稳定；这里固定 createdAt desc, id desc
        Page<SpectacleOrder> result = orderRepo.findAll(spec, PageRequest.of(pg - 1, sz,
                Sort.by(Sort.Direction.DESC, "createdAt").and(Sort.by(Sort.Direction.DESC, "id"))));

        long total = result.getTotalElements();
        List<SpectacleOrder> pageList = result.getContent();

        // ---- 指标卡统计口径（2026-12-17 列表页标准块）----
        // 只数 marketingType=FISSION + 本店的"全量"订单，不带任何筛选条件、不受分页影响。
        // 否则用户一筛选，指标卡上的数字就跟着变小，会被当成数据丢了。
        Specification<SpectacleOrder> countSpec = (root, q, cb) -> {
            List<Predicate> conds = new ArrayList<>();
            conds.add(cb.equal(root.get("marketingType"), "FISSION"));
            if (siteId != null) conds.add(cb.equal(root.get("storeId"), siteId));
            return cb.and(conds.toArray(new Predicate[0]));
        };
        long totalCount = orderRepo.count(countSpec);
        long paidCount = orderRepo.count(countSpec.and((root, q, cb) -> cb.equal(root.get("status"), "PAID")));
        long processingCount = orderRepo.count(countSpec.and((root, q, cb) -> cb.equal(root.get("status"), "PROCESSING")));
        long completedCount = orderRepo.count(countSpec.and((root, q, cb) -> cb.equal(root.get("status"), "COMPLETED")));
        long level1Count = orderRepo.count(countSpec.and((root, q, cb) -> cb.equal(root.get("fissionLevel"), "LEVEL1")));
        long level2Count = orderRepo.count(countSpec.and((root, q, cb) -> cb.equal(root.get("fissionLevel"), "LEVEL2")));

        model.addAttribute("orders", pageList);
        model.addAttribute("total", total);
        model.addAttribute("page", pg);
        model.addAttribute("size", sz);
        model.addAttribute("pages", result.getTotalPages());
        model.addAttribute("status", status);
        model.addAttribute("fissionLevel", fissionLevel);
        model.addAttribute("channelType", channelType);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("裂变订单", totalCount),
                ListStats.stat("已支付", paidCount, "ok"),
                ListStats.stat("加工中", processingCount, "warn"),
                ListStats.stat("已完成", completedCount, "accent"),
                ListStats.stat("一级裂变", level1Count),
                ListStats.stat("二级裂变", level2Count)
        ));
        model.addAttribute("pageTitle", "裂变订单");
        return "fission-orders";
    }
}
