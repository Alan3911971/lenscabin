package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;
import java.util.Locale;

@Controller
@RequestMapping("/admin/reviews")
public class AdminReviewController {

    private final ReviewRepository reviewRepository;

    public AdminReviewController(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    @GetMapping
    public String list(Model model) {
        List<Review> reviews = reviewRepository.findAllByOrderByCreatedAtDesc();
        model.addAttribute("reviews", reviews);
        // 指标卡：口径为全量评价（显示口径与列表状态徽章一致：SHOW / APPROVED 视为显示）
        long visible = 0;
        long ratingSum = 0;
        long ratingCnt = 0;
        for (Review r : reviews) {
            String st = r.getStatus() == null ? "" : r.getStatus().trim().toUpperCase(Locale.ROOT);
            if ("SHOW".equals(st) || "APPROVED".equals(st)) {
                visible++;
            }
            if (r.getRating() != null) {
                ratingSum += r.getRating();
                ratingCnt++;
            }
        }
        String avgRating = ratingCnt > 0 ? String.format(Locale.ROOT, "%.1f", (double) ratingSum / ratingCnt) : "-";
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("评价总数", reviews.size()),
                ListStats.stat("已显示", visible, "ok"),
                ListStats.stat("已隐藏", reviews.size() - visible, "warn"),
                ListStats.stat("平均评分", avgRating, "accent")
        ));
        return "admin/reviews";
    }

    @PostMapping("/toggle/{id}")
    public String toggleStatus(@PathVariable Long id) {
        Review review = reviewRepository.findById(id).orElse(null);
        if (review != null) {
            // 2026-11-23（QA 回归 M5）：口径统一成「已展示 = SHOW 或 APPROVED」。
            // 原来只认 SHOW，而 C 端提交写的是 APPROVED —— 后台点「隐藏」对 APPROVED 评论无效
            // （toggle 后又写回 SHOW，看起来像按钮没反应）。
            String current = review.getStatus() == null ? "" : review.getStatus().trim().toUpperCase(Locale.ROOT);
            boolean visible = "SHOW".equals(current) || "APPROVED".equals(current);
            review.setStatus(visible ? "HIDDEN" : "APPROVED");
            reviewRepository.save(review);
        }
        return "redirect:/admin/reviews";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id) {
        reviewRepository.deleteById(id);
        return "redirect:/admin/reviews";
    }
}