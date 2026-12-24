package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.GroupBuy;
import com.lenscabin.common.entity.GroupBuyInstance;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.GroupBuyInstanceRepository;
import com.lenscabin.common.repository.GroupBuyRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 - 拼团活动 + 团管理（营销中心） */
@Controller
@RequestMapping("/merchant/marketing")
public class MerchantMarketingGroupController {

    private final GroupBuyRepository groupRepo;
    private final GroupBuyInstanceRepository instanceRepo;
    private final MerchantProductRepository productRepo;
    private final ObjectMapper objectMapper;

    public MerchantMarketingGroupController(GroupBuyRepository groupRepo,
                                           GroupBuyInstanceRepository instanceRepo,
                                           MerchantProductRepository productRepo,
                                           ObjectMapper objectMapper) {
        this.groupRepo = groupRepo;
        this.instanceRepo = instanceRepo;
        this.productRepo = productRepo;
        this.objectMapper = objectMapper;
    }

    /** 可关联的商品（顾客端活动位靠 productId 跳转商品详情；不关联就只能展示文案） */
    private List<MerchantProduct> selectableProducts() {
        try {
            return productRepo.findByStatus("ACTIVE");
        } catch (Exception e) {
            return List.of();
        }
    }

    private boolean isAjax(HttpServletRequest req) {
        return "XMLHttpRequest".equals(req.getHeader("X-Requested-With"));
    }

    /** v9 工作台只读接口：返回本店拼团活动全量与概览统计 */
    @GetMapping("/group-buys/api/list")
    @ResponseBody
    public Map<String, Object> groupListApi() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<GroupBuy> all = storeId != null ? groupRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        long activeCount = all.stream().filter(g -> "ACTIVE".equals(g.getStatus())).count();
        long formedGroups = all.stream().mapToLong(GroupBuy::getFormedGroups).sum();
        long orderCount = all.stream().mapToLong(GroupBuy::getOrderCount).sum();

        List<Map<String, Object>> items = new ArrayList<>();
        for (GroupBuy g : all) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", g.getId());
            m.put("productId", g.getProductId());
            m.put("productName", g.getProductName());
            m.put("activityNo", g.getActivityNo());
            m.put("originalPrice", g.getOriginalPrice());
            m.put("groupPrice", g.getGroupPrice());
            m.put("groupType", g.getGroupType());
            m.put("groupSize", g.getGroupSize());
            m.put("maxGroups", g.getMaxGroups());
            m.put("formedGroups", g.getFormedGroups());
            m.put("orderCount", g.getOrderCount());
            m.put("saleAmount", g.getSaleAmount());
            m.put("channel", g.getChannel());
            m.put("activityType", g.getActivityType());
            m.put("supportCustomLens", g.getSupportCustomLens());
            m.put("startTime", g.getStartTime() == null ? null : g.getStartTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")));
            m.put("endTime", g.getEndTime() == null ? null : g.getEndTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")));
            m.put("status", g.getStatus());
            m.put("remark", g.getRemark());
            items.add(m);
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", all.size());
        stats.put("active", activeCount);
        stats.put("formedGroups", formedGroups);
        stats.put("orderCount", orderCount);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("groups", items);
        res.put("stats", stats);
        return res;
    }

    @GetMapping("/group-buys")
    public String list(@RequestParam(required = false) String groupType,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<GroupBuy> all = storeId != null ? groupRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        // 指标卡统计口径：本店全量拼团活动（不受 groupType/channel/status/keyword 筛选影响）
        long activeCount = all.stream().filter(g -> "ACTIVE".equals(g.getStatus())).count();
        long formedGroups = all.stream().mapToLong(GroupBuy::getFormedGroups).sum();
        long orderCount = all.stream().mapToLong(GroupBuy::getOrderCount).sum();
        BigDecimal saleAmount = all.stream()
                .map(g -> g.getSaleAmount() != null ? g.getSaleAmount() : BigDecimal.ZERO)
                .reduce(BigDecimal.ZERO, BigDecimal::add);
        List<GroupBuy> list = all;
        if (groupType != null && !groupType.isEmpty()) {
            list = list.stream().filter(g -> groupType.equals(g.getGroupType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(g -> channel.equals(g.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(g -> status.equals(g.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(g -> g.getProductName() != null && g.getProductName().toLowerCase().contains(kw)).collect(Collectors.toList());
        }
        model.addAttribute("groups", list);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("拼团活动", all.size()),
                ListStats.stat("生效中", activeCount, "ok"),
                ListStats.stat("已成团数", formedGroups, "accent"),
                ListStats.stat("活动订单数", orderCount),
                ListStats.stat("活动销售额", "¥" + saleAmount, "accent")
        ));
        model.addAttribute("groupType", groupType);
        model.addAttribute("channel", channel);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        // 关联商品下拉：供 v9 表单选择，选中即写 productId，顾客端可跳商品详情
        model.addAttribute("products", selectableProducts());
        model.addAttribute("pageTitle", "拼团活动");
        return "marketing/group-buys";
    }

    @PostMapping("/group-buys/save")
    public Object save(@RequestParam(required = false) Long id,
                       @RequestParam String productName,
                       @RequestParam(required = false) Long productId,
                       @RequestParam(required = false) BigDecimal originalPrice,
                       @RequestParam(required = false) BigDecimal groupPrice,
                       @RequestParam(defaultValue = "NORMAL") String groupType,
                       @RequestParam(defaultValue = "ALL") String channel,
                       @RequestParam(defaultValue = "GOODS") String activityType,
                       @RequestParam(defaultValue = "2") int groupSize,
                       @RequestParam(defaultValue = "N") String supportCustomLens,
                       @RequestParam(required = false) String ladderConfig,
                       @RequestParam(required = false) String startTime,
                       @RequestParam(required = false) String endTime,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String remark,
                       HttpServletRequest req,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        GroupBuy g = id != null ? groupRepo.findById(id).orElse(new GroupBuy()) : new GroupBuy();
        g.setStoreId(storeId != null ? storeId : 0L);
        g.setProductName(productName);
        // ★ 关联商品：选中后自动带出商品名为活动名，并写入 productId，
        //   顾客端（PC / 小程序）活动位据此跳商品详情；未关联时只有文案。
        g.setProductId(productId);
        if (productId != null) {
            productRepo.findById(productId).ifPresent(p -> {
                g.setProductName(p.getName());
                if (originalPrice == null && p.getRetailPrice() != null) g.setOriginalPrice(p.getRetailPrice());
            });
        }
        g.setOriginalPrice(originalPrice);
        g.setGroupPrice(groupPrice);
        g.setGroupType(groupType);
        g.setChannel(channel);
        g.setActivityType(activityType);
        g.setGroupSize(groupSize);
        g.setSupportCustomLens(supportCustomLens);
        g.setLadderConfig(ladderConfig);
        g.setStartTime(parseTime(startTime));
        g.setEndTime(parseTime(endTime));
        g.setRemark(remark);
        if (g.getActivityNo() == null) g.setActivityNo("GRP" + System.currentTimeMillis());
        if (status != null && !status.isEmpty()) g.setStatus(status);
        else if (g.getStatus() == null) g.setStatus("DRAFT");
        groupRepo.save(g);
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "拼团活动已保存：" + g.getProductName());
            res.put("id", g.getId());
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "拼团活动已保存：" + productName);
        return "redirect:/merchant/marketing/group-buys";
    }

    @PostMapping("/group-buys/toggle/{id}")
    public Object toggle(@PathVariable Long id, HttpServletRequest req, RedirectAttributes ra) {
        final String[] newStatus = new String[1];
        groupRepo.findById(id).ifPresent(g -> {
            g.setStatus("ACTIVE".equals(g.getStatus()) ? "DRAFT" : "ACTIVE");
            groupRepo.save(g);
            newStatus[0] = g.getStatus();
        });
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "拼团活动状态已切换");
            res.put("status", newStatus[0]);
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "拼团活动状态已切换");
        return "redirect:/merchant/marketing/group-buys";
    }

    @GetMapping("/group-instances")
    public String instances(@RequestParam(required = false) Long groupBuyId,
                            @RequestParam(required = false) String status,
                            Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<GroupBuyInstance> list;
        if (groupBuyId != null) {
            list = instanceRepo.findByGroupBuyIdOrderByCreatedAtDesc(groupBuyId);
        } else {
            list = storeId != null ? instanceRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        }
        // 指标卡统计口径：当前范围（本店/指定活动）全量拼团实例，先统计再按 status 筛选
        long totalCount = list.size();
        long pendingCount = list.stream().filter(i -> "PENDING".equals(i.getStatus())).count();
        long fullCount = list.stream().filter(i -> "FULL".equals(i.getStatus())).count();
        long completedCount = list.stream().filter(i -> "COMPLETED".equals(i.getStatus())).count();
        long failedCount = list.stream().filter(i -> "FAILED".equals(i.getStatus())).count();
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(i -> status.equals(i.getStatus())).collect(Collectors.toList());
        }
        model.addAttribute("instances", list);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("拼团实例", totalCount),
                ListStats.stat("拼团中", pendingCount, "warn"),
                ListStats.stat("已成团", fullCount, "accent"),
                ListStats.stat("已完成", completedCount, "ok"),
                ListStats.stat("已失败", failedCount, "danger")
        ));
        model.addAttribute("groupBuyId", groupBuyId);
        model.addAttribute("status", status);
        model.addAttribute("pageTitle", "拼团管理");
        return "marketing/group-instances";
    }

    @PostMapping("/group-instances/{id}/force-complete")
    public String forceComplete(@PathVariable Long id, RedirectAttributes ra) {
        instanceRepo.findById(id).ifPresent(i -> {
            i.setStatus("COMPLETED");
            i.setCompletedAt(LocalDateTime.now());
            instanceRepo.save(i);
        });
        ra.addFlashAttribute("success", "已手动成团");
        return "redirect:/merchant/marketing/group-instances";
    }

    @PostMapping("/group-instances/{id}/dissolve")
    public String dissolve(@PathVariable Long id, RedirectAttributes ra) {
        instanceRepo.findById(id).ifPresent(i -> {
            i.setStatus("FAILED");
            instanceRepo.save(i);
        });
        ra.addFlashAttribute("success", "已解散该团");
        return "redirect:/merchant/marketing/group-instances";
    }

    @PostMapping("/group-buys/delete/{id}")
    public Object delete(@PathVariable Long id, HttpServletRequest req, RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        final boolean[] ok = {false};
        final String[] name = {null};
        groupRepo.findById(id).ifPresent(g -> {
            if (storeId == null || storeId.equals(g.getStoreId())) {
                name[0] = g.getProductName();
                groupRepo.delete(g);
                ok[0] = true;
            }
        });
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", ok[0]);
            res.put("message", ok[0] ? ("拼团活动已删除：" + name[0]) : "无权删除该活动");
            return ResponseEntity.ok(res);
        }
        if (ok[0]) ra.addFlashAttribute("success", "拼团活动已删除：" + name[0]);
        else ra.addFlashAttribute("error", "无权删除该活动");
        return "redirect:/merchant/marketing/group-buys";
    }

    /** 导出 CSV（带 UTF-8 BOM；筛选参数与列表一致） */
    @GetMapping("/group-buys/export")
    public void export(@RequestParam(required = false) String groupType,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       HttpServletResponse resp) throws IOException {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<GroupBuy> list = storeId != null ? groupRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        if (groupType != null && !groupType.isEmpty()) {
            list = list.stream().filter(g -> groupType.equals(g.getGroupType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(g -> channel.equals(g.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(g -> status.equals(g.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(g -> g.getProductName() != null && g.getProductName().toLowerCase().contains(kw)).collect(Collectors.toList());
        }
        String fileName = URLEncoder.encode("拼团活动-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")), StandardCharsets.UTF_8) + ".csv";
        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        Writer w = resp.getWriter();
        w.write('\uFEFF');
        w.write("活动号,商品名称,拼团类型,原价,拼团价,已成团,订单数,销售额,渠道,支持定制,状态,开始时间,结束时间\r\n");
        for (GroupBuy g : list) {
            w.write(String.join(",",
                    csv(g.getActivityNo()), csv(g.getProductName()),
                    "LADDER".equals(g.getGroupType()) ? "阶梯拼团" : "普通拼团",
                    g.getOriginalPrice() != null ? g.getOriginalPrice().toPlainString() : "",
                    g.getGroupPrice() != null ? g.getGroupPrice().toPlainString() : "",
                    String.valueOf(g.getFormedGroups()), String.valueOf(g.getOrderCount()),
                    g.getSaleAmount() != null ? g.getSaleAmount().toPlainString() : "",
                    csv(g.getChannel()), "Y".equals(g.getSupportCustomLens()) ? "支持" : "不支持",
                    statusName(g.getStatus()),
                    g.getStartTime() != null ? g.getStartTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "",
                    g.getEndTime() != null ? g.getEndTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "")
                    + "\r\n");
        }
        w.flush();
    }

    private static String statusName(String st) {
        if ("ACTIVE".equals(st)) return "生效中";
        if ("ENDED".equals(st)) return "已结束";
        if ("CANCELLED".equals(st)) return "已取消";
        return "草稿";
    }

    /** CSV 字段转义 */
    private static String csv(String v) {
        if (v == null) return "";
        if (v.contains(",") || v.contains("\"") || v.contains("\n") || v.contains("\r")) {
            return "\"" + v.replace("\"", "\"\"") + "\"";
        }
        return v;
    }

    private LocalDateTime parseTime(String t) {
        if (t == null || t.isBlank()) return null;
        return t.length() == 16 ? LocalDateTime.parse(t + ":00") : LocalDateTime.parse(t);
    }
}
