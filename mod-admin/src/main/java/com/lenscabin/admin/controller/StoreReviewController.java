package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.entity.Review;
import com.lenscabin.common.entity.Site;
import com.lenscabin.common.repository.ProductRepository;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.common.repository.SiteRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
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

    @GetMapping({"", "/"})
    public String list(Model model) {
        Long storeId = SessionUtils.currentStoreId();

        List<Review> reviews = new ArrayList<>();
        for (Review r : reviewRepo.findAllByOrderByCreatedAtDesc()) {
            if (storeId != null && storeId.equals(r.getSiteId())) reviews.add(r);
        }

        String siteName = siteRepo.findByStoreId(storeId).stream()
                .findFirst().map(Site::getSiteName).orElse("门店" + storeId);

        Map<Long, String> productNames = new HashMap<>();
        for (Review r : reviews) {
            if (!productNames.containsKey(r.getProductId())) {
                productRepo.findById(r.getProductId()).ifPresent(p -> productNames.put(p.getId(), p.getName()));
            }
        }

        model.addAttribute("reviews", reviews);
        model.addAttribute("siteName", siteName);
        model.addAttribute("productNames", productNames);
        model.addAttribute("pageTitle", "评论管理");
        return "admin/store/reviews/list";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        Long storeId = SessionUtils.currentStoreId();
        Review r = reviewRepo.findById(id).orElse(null);
        if (r == null || storeId == null || !storeId.equals(r.getSiteId())) {
            ra.addFlashAttribute("error", "评论不存在或无权操作");
            return "redirect:/admin/store/reviews";
        }
        r.setStatus("SHOW".equals(r.getStatus()) ? "HIDDEN" : "SHOW");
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
