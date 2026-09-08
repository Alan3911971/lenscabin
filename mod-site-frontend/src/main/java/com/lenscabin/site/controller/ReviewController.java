package com.lenscabin.site.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.saas.filter.TenantFilter;
import com.lenscabin.saas.service.UserSession;
import jakarta.servlet.http.HttpSession;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

@Controller
@RequestMapping("/review")
public class ReviewController {

    private final ReviewRepository reviewRepository;

    public ReviewController(ReviewRepository reviewRepository) {
        this.reviewRepository = reviewRepository;
    }

    @GetMapping("/product/{productId}")
    @ResponseBody
    public List<Review> getProductReviews(@PathVariable Long productId) {
        return reviewRepository.findByProductIdAndStatusOrderByCreatedAtDesc(productId, "SHOW");
    }

    @GetMapping("/form")
    public String reviewForm(@RequestParam Long productId,
                             @RequestParam Long orderId,
                             @RequestParam(required = false) Long orderItemId,
                             HttpSession session, Model model) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";
        model.addAttribute("productId", productId);
        model.addAttribute("orderId", orderId);
        model.addAttribute("orderItemId", orderItemId);
        model.addAttribute("site", TenantFilter.getCurrentSite());
        model.addAttribute("review", new Review());
        return "site/review-form";
    }

    @PostMapping("/save")
    public String saveReview(@ModelAttribute Review review,
                             @RequestParam Long orderId,
                             HttpSession session) {
        UserSession user = AuthController.getCurrentUser(session);
        if (user == null) return "redirect:/login";

        Long siteId = TenantFilter.getCurrentSiteId();
        review.setSiteId(siteId);
        review.setUserId(user.getUserId());
        review.setUserNickname(user.getUsername());
        review.setStatus("SHOW");
        review.setCreatedAt(LocalDateTime.now());
        review.setUpdatedAt(LocalDateTime.now());
        reviewRepository.save(review);

        return "redirect:/order/detail/" + orderId;
    }

    @GetMapping("/count/{productId}")
    @ResponseBody
    public Map<String, Object> reviewCount(@PathVariable Long productId) {
        long count = reviewRepository.countByProductIdAndStatus(productId, "SHOW");
        return Map.of("count", count);
    }
}