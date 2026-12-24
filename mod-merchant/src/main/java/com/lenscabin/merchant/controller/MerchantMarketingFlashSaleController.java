package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FlashSale;
import com.lenscabin.common.entity.MerchantProduct;
import com.lenscabin.common.repository.FlashSaleRepository;
import com.lenscabin.common.repository.MerchantProductRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.Writer;
import java.math.BigDecimal;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 - 秒杀活动管理（营销中心） */
@Controller
@RequestMapping("/merchant/marketing/flash-sales")
public class MerchantMarketingFlashSaleController {

    private final FlashSaleRepository saleRepo;
    private final MerchantProductRepository productRepo;
    private final ObjectMapper objectMapper;

    public MerchantMarketingFlashSaleController(FlashSaleRepository saleRepo,
                                                MerchantProductRepository productRepo,
                                                ObjectMapper objectMapper) {
        this.saleRepo = saleRepo;
        this.productRepo = productRepo;
        this.objectMapper = objectMapper;
    }

    /** v9 工作台只读接口：返回本店秒杀活动全量与概览统计 */
    @GetMapping("/api/list")
    @ResponseBody
    public Map<String, Object> listApi() {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FlashSale> all = storeId != null ? saleRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        long activeCount = all.stream().filter(s -> "ACTIVE".equals(s.getStatus())).count();
        long endedCount = all.stream().filter(s -> "ENDED".equals(s.getStatus())).count();
        long totalStock = all.stream().mapToLong(FlashSale::getTotalStock).sum();
        long soldStock = all.stream().mapToLong(FlashSale::getSoldStock).sum();

        List<Map<String, Object>> items = new ArrayList<>();
        for (FlashSale s : all) {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("productId", s.getProductId());
            m.put("productName", s.getProductName());
            m.put("activityNo", s.getActivityNo());
            m.put("originalPrice", s.getOriginalPrice());
            m.put("seckillPrice", s.getSeckillPrice());
            m.put("seckillType", s.getSeckillType());
            m.put("channel", s.getChannel());
            m.put("totalStock", s.getTotalStock());
            m.put("soldStock", s.getSoldStock());
            m.put("limitPerPerson", s.getLimitPerPerson());
            m.put("storeRedeemOnly", s.getStoreRedeemOnly());
            m.put("supportCustomDegree", s.getSupportCustomDegree());
            m.put("startTime", s.getStartTime() == null ? null : s.getStartTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")));
            m.put("endTime", s.getEndTime() == null ? null : s.getEndTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm")));
            m.put("status", s.getStatus());
            m.put("remark", s.getRemark());
            items.add(m);
        }

        Map<String, Object> stats = new LinkedHashMap<>();
        stats.put("total", all.size());
        stats.put("active", activeCount);
        stats.put("ended", endedCount);
        stats.put("totalStock", totalStock);
        stats.put("soldStock", soldStock);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("success", true);
        res.put("sales", items);
        res.put("stats", stats);
        return res;
    }

    /** 可关联的商品（顾客端活动位靠 productId 跳转商品详情；不关联就只能展示文案） */
    private List<MerchantProduct> selectableProducts() {
        try {
            return productRepo.findByStatus("ACTIVE");
        } catch (Exception e) {
            return List.of();
        }
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String seckillType,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FlashSale> all = storeId != null ? saleRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        // 指标卡统计口径：本店全量秒杀活动（不受 seckillType/channel/status/keyword 筛选影响）
        long activeCount = all.stream().filter(s -> "ACTIVE".equals(s.getStatus())).count();
        long endedCount = all.stream().filter(s -> "ENDED".equals(s.getStatus())).count();
        long totalStock = all.stream().mapToLong(FlashSale::getTotalStock).sum();
        long soldStock = all.stream().mapToLong(FlashSale::getSoldStock).sum();
        List<FlashSale> list = all;
        if (seckillType != null && !seckillType.isEmpty()) {
            list = list.stream().filter(s -> seckillType.equals(s.getSeckillType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(s -> channel.equals(s.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(s -> status.equals(s.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(s -> s.getProductName() != null && s.getProductName().toLowerCase().contains(kw)
                    || (s.getActivityNo() != null && s.getActivityNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }
        model.addAttribute("sales", list);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("秒杀活动", all.size()),
                ListStats.stat("生效中", activeCount, "ok"),
                ListStats.stat("已结束", endedCount),
                ListStats.stat("总库存", totalStock),
                ListStats.stat("已售数量", soldStock, "accent")
        ));
        model.addAttribute("seckillType", seckillType);
        model.addAttribute("channel", channel);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        // 关联商品下拉：供 v9 表单选择，选中即写 productId，顾客端可跳商品详情
        model.addAttribute("products", selectableProducts());
        model.addAttribute("pageTitle", "秒杀活动");
        return "marketing/flash-sales";
    }

    @PostMapping("/save")
    public Object save(@RequestParam(required = false) Long id,
                       @RequestParam String productName,
                       @RequestParam(required = false) Long productId,
                       @RequestParam(required = false) BigDecimal originalPrice,
                       @RequestParam BigDecimal seckillPrice,
                       @RequestParam(defaultValue = "GOODS") String seckillType,
                       @RequestParam(defaultValue = "ALL") String channel,
                       @RequestParam(defaultValue = "0") int totalStock,
                       @RequestParam(defaultValue = "1") int limitPerPerson,
                       @RequestParam(defaultValue = "N") String supportCustomDegree,
                       @RequestParam(defaultValue = "N") String storeRedeemOnly,
                       @RequestParam(defaultValue = "24") Integer customDegreeDeadlineHours,
                       @RequestParam(required = false) String startTime,
                       @RequestParam(required = false) String endTime,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String remark,
                       HttpServletRequest req,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        FlashSale s = id != null ? saleRepo.findById(id).orElse(new FlashSale()) : new FlashSale();
        s.setStoreId(storeId != null ? storeId : 0L);
        s.setProductName(productName);
        // ★ 关联商品：选中后自动带出商品名为活动名，并写入 productId，
        //   顾客端（PC / 小程序）活动位据此跳商品详情；未关联时只有文案。
        s.setProductId(productId);
        if (productId != null) {
            productRepo.findById(productId).ifPresent(p -> {
                s.setProductName(p.getName());
                if (originalPrice == null && p.getRetailPrice() != null) s.setOriginalPrice(p.getRetailPrice());
            });
        }
        s.setOriginalPrice(originalPrice);
        s.setSeckillPrice(seckillPrice);
        s.setSeckillType(seckillType);
        s.setChannel(channel);
        s.setTotalStock(totalStock);
        s.setLimitPerPerson(limitPerPerson);
        s.setSupportCustomDegree(supportCustomDegree);
        s.setStoreRedeemOnly(storeRedeemOnly);
        s.setCustomDegreeDeadlineHours(customDegreeDeadlineHours);
        s.setStartTime(parseTime(startTime));
        s.setEndTime(parseTime(endTime));
        s.setRemark(remark);
        if (s.getActivityNo() == null) s.setActivityNo("SEC" + System.currentTimeMillis());
        if (status != null && !status.isEmpty()) s.setStatus(status);
        else if (s.getStatus() == null) s.setStatus("DRAFT");
        saleRepo.save(s);
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "秒杀活动已保存：" + s.getProductName());
            res.put("id", s.getId());
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "秒杀活动已保存：" + productName);
        return "redirect:/merchant/marketing/flash-sales";
    }

    private boolean isAjax(HttpServletRequest req) {
        return "XMLHttpRequest".equals(req.getHeader("X-Requested-With"));
    }

    @PostMapping("/toggle/{id}")
    public Object toggle(@PathVariable Long id, HttpServletRequest req, RedirectAttributes ra) {
        final String[] newStatus = new String[1];
        saleRepo.findById(id).ifPresent(s -> {
            s.setStatus("ACTIVE".equals(s.getStatus()) ? "DRAFT" : "ACTIVE");
            saleRepo.save(s);
            newStatus[0] = s.getStatus();
        });
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", true);
            res.put("message", "秒杀活动状态已切换");
            res.put("status", newStatus[0]);
            return ResponseEntity.ok(res);
        }
        ra.addFlashAttribute("success", "秒杀活动状态已切换");
        return "redirect:/merchant/marketing/flash-sales";
    }

    @PostMapping("/delete/{id}")
    public Object delete(@PathVariable Long id, HttpServletRequest req, RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        final boolean[] ok = {false};
        final String[] name = {null};
        saleRepo.findById(id).ifPresent(s -> {
            if (storeId == null || storeId.equals(s.getStoreId())) {
                name[0] = s.getProductName();
                saleRepo.delete(s);
                ok[0] = true;
            }
        });
        if (isAjax(req)) {
            Map<String, Object> res = new LinkedHashMap<>();
            res.put("success", ok[0]);
            res.put("message", ok[0] ? ("秒杀活动已删除：" + name[0]) : "无权删除该活动");
            return ResponseEntity.ok(res);
        }
        if (ok[0]) ra.addFlashAttribute("success", "秒杀活动已删除：" + name[0]);
        else ra.addFlashAttribute("error", "无权删除该活动");
        return "redirect:/merchant/marketing/flash-sales";
    }

    /** 导出 CSV（带 UTF-8 BOM，Excel 直接打开不乱码；筛选参数与列表一致） */
    @GetMapping("/export")
    public void export(@RequestParam(required = false) String seckillType,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       HttpServletResponse resp) throws IOException {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<FlashSale> list = storeId != null ? saleRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        if (seckillType != null && !seckillType.isEmpty()) {
            list = list.stream().filter(s -> seckillType.equals(s.getSeckillType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(s -> channel.equals(s.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(s -> status.equals(s.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(s -> (s.getProductName() != null && s.getProductName().toLowerCase().contains(kw))
                    || (s.getActivityNo() != null && s.getActivityNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }
        String fileName = URLEncoder.encode("秒杀活动-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")), StandardCharsets.UTF_8) + ".csv";
        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        Writer w = resp.getWriter();
        w.write('\uFEFF');
        w.write("活动号,商品名称,品类,原价,秒杀价,总库存,已售,渠道,支持定制,状态,开始时间,结束时间\r\n");
        for (FlashSale s : list) {
            w.write(String.join(",",
                    csv(s.getActivityNo()), csv(s.getProductName()), seckillTypeName(s.getSeckillType()),
                    s.getOriginalPrice() != null ? s.getOriginalPrice().toPlainString() : "",
                    s.getSeckillPrice() != null ? s.getSeckillPrice().toPlainString() : "",
                    String.valueOf(s.getTotalStock()), String.valueOf(s.getSoldStock()),
                    csv(s.getChannel()), "Y".equals(s.getSupportCustomDegree()) ? "支持" : "不支持",
                    statusName(s.getStatus()),
                    s.getStartTime() != null ? s.getStartTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "",
                    s.getEndTime() != null ? s.getEndTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "")
                    + "\r\n");
        }
        w.flush();
    }

    private static String seckillTypeName(String t) {
        if ("SERVICE".equals(t)) return "服务";
        if ("LENS".equals(t)) return "镜片";
        return "成品";
    }

    private static String statusName(String st) {
        if ("ACTIVE".equals(st)) return "生效中";
        if ("ENDED".equals(st)) return "已结束";
        if ("CANCELLED".equals(st)) return "已取消";
        return "草稿";
    }

    /** CSV 字段转义：含逗号/引号/换行时用双引号包裹 */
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
