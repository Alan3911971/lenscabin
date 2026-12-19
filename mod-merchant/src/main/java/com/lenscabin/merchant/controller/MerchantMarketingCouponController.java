package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Coupon;
import com.lenscabin.common.repository.CouponRepository;
import com.lenscabin.common.util.ListStats;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import jakarta.servlet.http.HttpServletResponse;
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

/** 商家后台 - 优惠券管理（营销中心） */
@Controller
@RequestMapping("/merchant/marketing/coupons")
public class MerchantMarketingCouponController {

    private final CouponRepository couponRepo;

    public MerchantMarketingCouponController(CouponRepository couponRepo) {
        this.couponRepo = couponRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String type,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Coupon> all = storeId != null ? couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        // 指标卡统计口径：本店全量优惠券（不受 type/channel/status/keyword 筛选影响）
        long activeCount = all.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        long draftCount = all.stream().filter(c -> "DRAFT".equals(c.getStatus())).count();
        long endedCount = all.stream().filter(c -> "ENDED".equals(c.getStatus())).count();
        long issuedTotal = all.stream().mapToLong(Coupon::getIssuedQuantity).sum();
        long usedTotal = all.stream().mapToLong(Coupon::getUsedQuantity).sum();
        List<Coupon> list = all;
        if (type != null && !type.isEmpty()) {
            list = list.stream().filter(c -> type.equals(c.getCouponType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(c -> channel.equals(c.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(c -> status.equals(c.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(c -> (c.getTitle() != null && c.getTitle().toLowerCase().contains(kw))
                    || (c.getCouponNo() != null && c.getCouponNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }
        model.addAttribute("coupons", list);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("优惠券总数", all.size()),
                ListStats.stat("生效中", activeCount, "ok"),
                ListStats.stat("草稿", draftCount, "warn"),
                ListStats.stat("已结束", endedCount),
                ListStats.stat("发放总量", issuedTotal, "accent"),
                ListStats.stat("已核销", usedTotal, "ok")
        ));
        model.addAttribute("type", type);
        model.addAttribute("channel", channel);
        model.addAttribute("status", status);
        model.addAttribute("keyword", keyword);
        model.addAttribute("pageTitle", "优惠券管理");
        return "marketing/coupons";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String title,
                       @RequestParam(defaultValue = "FULL_REDUCTION") String couponType,
                       @RequestParam(required = false) BigDecimal discountAmount,
                       @RequestParam(required = false) BigDecimal thresholdAmount,
                       @RequestParam(required = false) BigDecimal discountRate,
                       @RequestParam(defaultValue = "ALL") String channel,
                       @RequestParam(defaultValue = "ALL") String applicableScope,
                       @RequestParam(defaultValue = "1") int limitPerPerson,
                       @RequestParam(defaultValue = "100") int totalQuantity,
                       @RequestParam(required = false) String startTime,
                       @RequestParam(required = false) String endTime,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String remark,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        Coupon c = id != null ? couponRepo.findById(id).orElse(new Coupon()) : new Coupon();
        c.setStoreId(storeId != null ? storeId : 0L);
        c.setTitle(title);
        c.setCouponType(couponType);
        c.setDiscountAmount(discountAmount);
        c.setThresholdAmount(thresholdAmount);
        c.setDiscountRate(discountRate);
        c.setChannel(channel);
        c.setApplicableScope(applicableScope);
        c.setLimitPerPerson(limitPerPerson);
        c.setTotalQuantity(totalQuantity);
        c.setStartTime(parseTime(startTime));
        c.setEndTime(parseTime(endTime));
        c.setRemark(remark);
        if (c.getCouponNo() == null) c.setCouponNo("CPN" + System.currentTimeMillis());
        if (status != null && !status.isEmpty()) c.setStatus(status);
        else if (c.getStatus() == null) c.setStatus("DRAFT");
        couponRepo.save(c);
        ra.addFlashAttribute("success", "优惠券已保存：" + title);
        return "redirect:/merchant/marketing/coupons";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        couponRepo.findById(id).ifPresent(c -> {
            c.setStatus("ACTIVE".equals(c.getStatus()) ? "DRAFT" : "ACTIVE");
            couponRepo.save(c);
        });
        ra.addFlashAttribute("success", "优惠券状态已切换");
        return "redirect:/merchant/marketing/coupons";
    }

    /** 导出 CSV（带 UTF-8 BOM；筛选参数与列表一致） */
    @GetMapping("/export")
    public void export(@RequestParam(required = false) String type,
                       @RequestParam(required = false) String channel,
                       @RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       HttpServletResponse resp) throws IOException {
        Long storeId = MerchantSessionUtils.currentStoreId();
        List<Coupon> list = storeId != null ? couponRepo.findByStoreIdOrderByCreatedAtDesc(storeId) : List.of();
        if (type != null && !type.isEmpty()) {
            list = list.stream().filter(c -> type.equals(c.getCouponType())).collect(Collectors.toList());
        }
        if (channel != null && !channel.isEmpty()) {
            list = list.stream().filter(c -> channel.equals(c.getChannel())).collect(Collectors.toList());
        }
        if (status != null && !status.isEmpty()) {
            list = list.stream().filter(c -> status.equals(c.getStatus())).collect(Collectors.toList());
        }
        if (keyword != null && !keyword.isEmpty()) {
            String kw = keyword.trim().toLowerCase();
            list = list.stream().filter(c -> (c.getTitle() != null && c.getTitle().toLowerCase().contains(kw))
                    || (c.getCouponNo() != null && c.getCouponNo().toLowerCase().contains(kw))).collect(Collectors.toList());
        }
        String fileName = URLEncoder.encode("优惠券-" + LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyyMMdd-HHmm")), StandardCharsets.UTF_8) + ".csv";
        resp.setContentType("text/csv;charset=UTF-8");
        resp.setHeader("Content-Disposition", "attachment; filename=\"" + fileName + "\"");
        Writer w = resp.getWriter();
        w.write('\uFEFF');
        w.write("券号,标题,类型,优惠面额,使用门槛,发放数,核销数,渠道,状态,开始时间,结束时间\r\n");
        for (Coupon c : list) {
            w.write(String.join(",",
                    csv(c.getCouponNo()), csv(c.getTitle()), couponTypeName(c.getCouponType()),
                    c.getDiscountAmount() != null ? c.getDiscountAmount().toPlainString() : "",
                    c.getThresholdAmount() != null ? c.getThresholdAmount().toPlainString() : "",
                    String.valueOf(c.getIssuedQuantity()), String.valueOf(c.getUsedQuantity()),
                    csv(c.getChannel()), statusName(c.getStatus()),
                    c.getStartTime() != null ? c.getStartTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "",
                    c.getEndTime() != null ? c.getEndTime().format(DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm")) : "")
                    + "\r\n");
        }
        w.flush();
    }

    private static String couponTypeName(String t) {
        if ("DISCOUNT".equals(t)) return "折扣券";
        if ("NO_THRESHOLD".equals(t)) return "无门槛券";
        if ("FREE_SERVICE".equals(t)) return "服务券";
        if ("CATEGORY".equals(t)) return "品类券";
        return "满减券";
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
