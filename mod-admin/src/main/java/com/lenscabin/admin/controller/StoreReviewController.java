package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.entity.Review;
import com.lenscabin.common.entity.Site;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * 门店后台 — 评论管理（2026-08-06 reasonix 接线孤儿模板）
 * 路径: /admin/store/reviews
 */
@Controller
@RequestMapping("/admin/store/reviews")
public class StoreReviewController {

    private final ReviewRepository reviewRepo;
    private final SiteRepository siteRepo;
    private final ProductRepository productRepo;

    public StoreReviewController(ReviewRepository reviewRepo,
                                 SiteRepository siteRepo,
                                 ProductRepository productRepo) {
        this.reviewRepo = reviewRepo;
        this.siteRepo = siteRepo;
        this.productRepo = productRepo;
    }

    /** 评论状态筛选：SHOW = 显示中（含 APPROVED），HIDDEN = 已隐藏 */
    static boolean isShown(Review r) {
        return "SHOW".equals(r.getStatus()) || "APPROVED".equals(r.getStatus());
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) String keyword,
                       Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();

        List<Review> all = new ArrayList<>();
        for (Review r : reviewRepo.findAllByOrderByCreatedAtDesc()) {
            if (storeId != null && storeId.equals(r.getSiteId())) all.add(r);
        }

        String siteName = siteRepo.findByStoreId(storeId).stream()
                .findFirst().map(Site::getSiteName).orElse("门店" + storeId);

        Map<Long, String> productNames = new HashMap<>();
        for (Review r : all) {
            if (!productNames.containsKey(r.getProductId())) {
                productRepo.findById(r.getProductId()).ifPresent(p -> productNames.put(p.getId(), p.getName()));
            }
        }

        String currentStatus = ("SHOW".equals(status) || "HIDDEN".equals(status)) ? status : "ALL";
        String kw = (keyword == null || keyword.isBlank()) ? null : keyword.trim().toLowerCase();
        List<Review> reviews = all.stream()
                .filter(r -> "ALL".equals(currentStatus) || ("SHOW".equals(currentStatus) == isShown(r)))
                .filter(r -> kw == null || containsText(r.getUserNickname(), kw) || containsText(r.getContent(), kw)
                        || containsText(productNames.get(r.getProductId()), kw))
                .toList();

        long shown = all.stream().filter(StoreReviewController::isShown).count();
        double avgRating = all.isEmpty() ? 0.0
                : all.stream().filter(r -> r.getRating() != null).mapToInt(Review::getRating).average().orElse(0.0);

        model.addAttribute("reviews", reviews);
        model.addAttribute("siteName", siteName);
        model.addAttribute("productNames", productNames);
        model.addAttribute("currentStatus", currentStatus);
        model.addAttribute("keyword", kw);
        model.addAttribute("countAll", all.size());
        model.addAttribute("countShown", shown);
        model.addAttribute("countHidden", all.size() - shown);
        model.addAttribute("avgRating", avgRating);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("评论总数", all.size(), "accent"),
                ListStats.stat("平均评分", String.format(Locale.ROOT, "%.1f", avgRating), ""),
                ListStats.stat("显示中", shown, "ok"),
                ListStats.stat("已隐藏", all.size() - shown, "")
        ));
        model.addAttribute("pageTitle", "评论管理");
        return "admin/store/reviews/list";
    }

    private static boolean containsText(String s, String kw) {
        return s != null && s.toLowerCase().contains(kw);
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        Review r = reviewRepo.findById(id).orElse(null);
        if (r == null || storeId == null || !storeId.equals(r.getSiteId())) {
            ra.addFlashAttribute("error", "评论不存在或无权操作");
            return "redirect:/admin/store/reviews";
        }
        // 2026-11-23（QA 回归 M5）：可见口径 = SHOW（历史/默认）或 APPROVED（C 端现行写入）；
        // 隐藏后统一写 APPROVED 恢复展示，避免对 APPROVED 评论点「隐藏」时把状态写回 SHOW 的假切换。
        String current = r.getStatus() == null ? "" : r.getStatus().trim().toUpperCase(Locale.ROOT);
        boolean visible = "SHOW".equals(current) || "APPROVED".equals(current);
        r.setStatus(visible ? "HIDDEN" : "APPROVED");
        reviewRepo.save(r);
        ra.addFlashAttribute("success", "评论状态已切换");
        return "redirect:/admin/store/reviews";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        Review r = reviewRepo.findById(id).orElse(null);
        if (r == null || storeId == null || !storeId.equals(r.getSiteId())) {
            ra.addFlashAttribute("error", "评论不存在或无权操作");
            return "redirect:/admin/store/reviews";
        }
        reviewRepo.deleteById(id);
        ra.addFlashAttribute("success", "评论已删除");
        return "redirect:/admin/store/reviews";
    }
}
