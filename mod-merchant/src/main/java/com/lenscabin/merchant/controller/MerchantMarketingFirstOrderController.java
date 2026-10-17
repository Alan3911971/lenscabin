package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.FirstOrderDiscount;
import com.lenscabin.common.repository.FirstOrderDiscountRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Optional;

/**
 * 商家后台 - 新用户首单优惠（营销中心）
 * 配置：是否启用 / 折扣率 / 活动到期时间 / 首页公告文案与开关
 * 生效后：小程序首页公告栏展示文案，首单客户下单整单自动打折
 */
@Controller
@RequestMapping("/merchant/marketing/first-order")
public class MerchantMarketingFirstOrderController {

    private static final DateTimeFormatter FMT = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm");

    private final FirstOrderDiscountRepository repo;

    public MerchantMarketingFirstOrderController(FirstOrderDiscountRepository repo) {
        this.repo = repo;
    }

    /** 活动当前是否真实生效：启用 且 (无到期时间 或 未过期) */
    public static boolean isActive(FirstOrderDiscount c) {
        if (c == null || c.getEnabled() == null || c.getEnabled() != 1) return false;
        return c.getEndTime() == null || LocalDateTime.now().isBefore(c.getEndTime());
    }

    @GetMapping({"", "/"})
    public String page(Model model) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        if (storeId == null) storeId = 1L;
        FirstOrderDiscount cfg = repo.findFirstByStoreId(storeId).orElse(null);
        if (cfg == null) {
            cfg = new FirstOrderDiscount();
            cfg.setStoreId(storeId);
            cfg.setEnabled(0);
            cfg.setDiscountRate(new BigDecimal("0.80"));
            cfg.setNoticeEnabled(1);
            cfg.setNoticeText("🎉 新用户首单享 8 折优惠 · 免费镜片升级 · 30 天无理由退换");
        }
        model.addAttribute("cfg", cfg);
        model.addAttribute("active", isActive(cfg));
        // 公告最终文案 = 文案 + 自动追加的活动截止时间（小程序 / PC 官网拿到的就是这一份）
        model.addAttribute("noticePreview", isActive(cfg) ? cfg.noticeTextWithDeadline() : null);
        model.addAttribute("endTimeStr", cfg.getEndTime() != null ? cfg.getEndTime().format(FMT) : "");
        model.addAttribute("pageTitle", "首单优惠");
        return "marketing/first-order";
    }

    @PostMapping("/save")
    public String save(@RequestParam(defaultValue = "0") int enabled,
                       @RequestParam(required = false) String discountRate,
                       @RequestParam(required = false) String endTime,
                       @RequestParam(defaultValue = "0") int noticeEnabled,
                       @RequestParam(required = false) String noticeText,
                       RedirectAttributes ra) {
        Long storeId = MerchantSessionUtils.currentStoreId();
        if (storeId == null) storeId = 1L;

        FirstOrderDiscount cfg = repo.findFirstByStoreId(storeId).orElseGet(FirstOrderDiscount::new);
        cfg.setStoreId(storeId);
        cfg.setEnabled(enabled == 1 ? 1 : 0);
        cfg.setNoticeEnabled(noticeEnabled == 1 ? 1 : 0);

        BigDecimal rate;
        try {
            rate = new BigDecimal(discountRate == null || discountRate.trim().isEmpty() ? "0.80" : discountRate.trim());
        } catch (Exception e) {
            ra.addFlashAttribute("error", "折扣率格式不正确，请填 0.01~0.99 之间的数字（如 0.80 表示 8 折）");
            return "redirect:/merchant/marketing/first-order";
        }
        if (rate.compareTo(BigDecimal.ZERO) <= 0 || rate.compareTo(BigDecimal.ONE) >= 0) {
            ra.addFlashAttribute("error", "折扣率必须在 0.01 ~ 0.99 之间（0.80 = 8 折）");
            return "redirect:/merchant/marketing/first-order";
        }
        cfg.setDiscountRate(rate.setScale(2, RoundingMode.HALF_UP));

        if (endTime != null && !endTime.trim().isEmpty()) {
            try {
                cfg.setEndTime(LocalDateTime.parse(endTime.trim(), FMT));
            } catch (Exception e) {
                ra.addFlashAttribute("error", "到期时间格式不正确");
                return "redirect:/merchant/marketing/first-order";
            }
        } else {
            cfg.setEndTime(null); // 留空 = 长期有效
        }

        if (noticeText != null && noticeText.length() > 200) noticeText = noticeText.substring(0, 200);
        cfg.setNoticeText(noticeText == null || noticeText.trim().isEmpty() ? null : noticeText.trim());
        cfg.setUpdatedAt(LocalDateTime.now());
        repo.save(cfg);

        ra.addFlashAttribute("success", "首单优惠已保存" + (cfg.getEnabled() == 1 ? "（当前：启用中）" : "（当前：已停用）"));
        return "redirect:/merchant/marketing/first-order";
    }
}
