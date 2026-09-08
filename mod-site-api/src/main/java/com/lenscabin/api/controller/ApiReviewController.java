package com.lenscabin.api.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.repository.ReviewRepository;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.*;

@RestController
@RequestMapping("/api/v1/reviews")
public class ApiReviewController {

    private final ReviewRepository reviewRepo;

    public ApiReviewController(ReviewRepository reviewRepo) {
        this.reviewRepo = reviewRepo;
    }

    @GetMapping
    public ResponseEntity<Map<String, Object>> list(@RequestParam Long productId) {
        Map<String, Object> r = new HashMap<>();
        r.put("success", true);
        r.put("reviews", reviewRepo.findByProductIdAndStatusOrderByCreatedAtDesc(productId, "APPROVED"));
        return ResponseEntity.ok(r);
    }

    @PostMapping("/submit")
    public ResponseEntity<Map<String, Object>> submit(@RequestBody Map<String, Object> body) {
        Map<String, Object> r = new HashMap<>();
        Review review = new Review();
        review.setProductId(Long.valueOf(body.get("productId").toString()));
        review.setUserId(Long.valueOf(body.get("userId").toString()));
        review.setContent((String)body.get("content"));
        if (body.containsKey("rating")) review.setRating(Integer.parseInt(body.get("rating").toString()));
        if (body.containsKey("images")) review.setImages((String)body.get("images"));
        review.setStatus("APPROVED");
        review.setCreatedAt(LocalDateTime.now());
        reviewRepo.save(review);
        r.put("success", true); r.put("reviewId", review.getId());
        return ResponseEntity.ok(r);
    }
}
