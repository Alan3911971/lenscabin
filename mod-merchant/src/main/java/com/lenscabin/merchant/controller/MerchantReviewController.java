package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Review;
import com.lenscabin.common.repository.ReviewRepository;
import com.lenscabin.merchant.config.MerchantSessionUtils;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.time.LocalDateTime;
import java.util.*;
import java.util.stream.Collectors;

/** 商家后台 — 评论管理（眼镜行业维度） */
@Controller
@RequestMapping("/merchant")
public class MerchantReviewController {

    private final ReviewRepository reviewRepo;

    public MerchantReviewController(ReviewRepository reviewRepo) {
        this.reviewRepo = reviewRepo;
    }

    // @GetMapping("/comments") -- removed: conflicts with MerchantCommentController (@RequestMapping("/merchant/comments"))
    public String list(@RequestParam(required = false) String status,
                       @RequestParam(required = false) Integer rating,
                       @RequestParam(required = false) String lensType,
                       @RequestParam(required = false) String refractiveIndex,
                       @RequestParam(required = false) String hasPrescriptionService,
                       @RequestParam(required = false) String keyword,
                       @RequestParam(required = false) String startDate,
                       @RequestParam(required = false) String endDate,
                       @RequestParam(defaultValue = "1") int page,
                       @RequestParam(defaultValue = "10") int size,
                       Model model) {
        Long siteId = MerchantSessionUtils.currentSiteId();
        List<Review> list;
        if (siteId != null) {
            list = reviewRepo.findBySiteIdOrderByCreatedAtDesc(siteId);
        } else {
            list = reviewRepo.findAllByOrderByCreatedAtDesc();
        }

        final String fStatus = status;
        final Integer fRating = rating;
        final String fLensType = lensType;
        final String fRefractiveIndex = refractiveIndex;
        final String fHasRx = hasPrescriptionService;
        final String fKw = keyword != null ? keyword.trim().toLowerCase() : null;
        final String fStart = startDate;
        final String fEnd = endDate;

        if (fStatus != null && !fStatus.isEmpty()) {
            list = list.stream().filter(r -> fStatus.equals(r.getStatus())).collect(Collectors.toList());
        }
        if (fRating != null && fRating >= 1 && fRating <= 5) {
            list = list.stream().filter(r -> fRating.equals(r.getRating())).collect(Collectors.toList());
        }
        if (fLensType != null && !fLensType.isEmpty()) {
            list = list.stream().filter(r -> fLensType.equals(r.getLensType())).collect(Collectors.toList());
        }
        if (fRefractiveIndex != null && !fRefractiveIndex.isEmpty()) {
            list = list.stream().filter(r -> fRefractiveIndex.equals(r.getRefractiveIndex())).collect(Collectors.toList());
        }
        if (fHasRx != null && !fHasRx.isEmpty()) {
            boolean val = "YES".equalsIgnoreCase(fHasRx);
            list = list.stream().filter(r -> r.getHasPrescriptionService() != null && r.getHasPrescriptionService() == val).collect(Collectors.toList());
        }
        if (fKw != null && !fKw.isEmpty()) {
            list = list.stream().filter(r ->
                    (r.getContent() != null && r.getContent().toLowerCase().contains(fKw))
                            || (r.getUserNickname() != null && r.getUserNickname().toLowerCase().contains(fKw))
            ).collect(Collectors.toList());
        }
        if (fStart != null && !fStart.isEmpty()) {
            LocalDateTime start = parseDate(fStart);
            list = list.stream().filter(r -> r.getCreatedAt() != null && !r.getCreatedAt().isBefore(start)).collect(Collectors.toList());
        }
        if (fEnd != null && !fEnd.isEmpty()) {
            LocalDateTime end = parseDate(fEnd);
            list = list.stream().filter(r -> r.getCreatedAt() != null && !r.getCreatedAt().isAfter(end)).collect(Collectors.toList());
        }

        int total = list.size();
        int startIdx = (page - 1) * size;
        List<Review> pageList = startIdx >= total ? Collections.emptyList() : list.subList(startIdx, Math.min(startIdx + size, total));

        model.addAttribute("reviews", pageList);
        model.addAttribute("page", page);
        model.addAttribute("size", size);
        model.addAttribute("total", total);
        model.addAttribute("pages", (int) Math.ceil((double) total / size));
        model.addAttribute("status", status);
        model.addAttribute("rating", rating);
        model.addAttribute("lensType", lensType);
        model.addAttribute("refractiveIndex", refractiveIndex);
        model.addAttribute("hasPrescriptionService", hasPrescriptionService);
        model.addAttribute("keyword", keyword);
        model.addAttribute("startDate", startDate);
        model.addAttribute("endDate", endDate);
        model.addAttribute("pageTitle", "评论管理");
        return "comments";
    }

    // @PostMapping("/comments/reply/{id}") -- removed 2026-11-23:
    //   评论管理已统一收口到 MerchantCommentController（/merchant/comments/** 的唯一属主），
    //   这里再留一份会产生 Ambiguous mapping（Spring 启动直接失败）。方法体保留仅作参考，不再映射路由。
    public String reply(@PathVariable Long id,
                        @RequestParam String reply,
                        RedirectAttributes ra) {
        reviewRepo.findById(id).ifPresent(r -> {
            r.setMerchantReply(reply);
            r.setMerchantReplyAt(LocalDateTime.now());
            reviewRepo.save(r);
        });
        ra.addFlashAttribute("success", "回复已保存");
        return "redirect:/merchant/comments";
    }

    // @PostMapping("/comments/toggle/{id}") -- removed: conflicts with MerchantCommentController
    public String toggle(@PathVariable Long id, RedirectAttributes ra) {
        reviewRepo.findById(id).ifPresent(r -> {
            r.setStatus("SHOW".equals(r.getStatus()) ? "HIDDEN" : "SHOW");
            reviewRepo.save(r);
        });
        ra.addFlashAttribute("success", "状态已切换");
        return "redirect:/merchant/comments";
    }

    private LocalDateTime parseDate(String s) {
        return LocalDateTime.parse(s + "T00:00:00");
    }
}
