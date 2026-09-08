package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.repository.ReviewRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.util.List;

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
        return "admin/reviews";
    }

    @PostMapping("/toggle/{id}")
    public String toggleStatus(@PathVariable Long id) {
        Review review = reviewRepository.findById(id).orElse(null);
        if (review != null) {
            review.setStatus("SHOW".equals(review.getStatus()) ? "HIDDEN" : "SHOW");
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