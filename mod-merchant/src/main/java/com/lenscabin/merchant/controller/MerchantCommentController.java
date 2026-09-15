package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.SocialComment;
import com.lenscabin.common.repository.SocialCommentRepository;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 评论管理 */
@Controller
@RequestMapping("/merchant/comments")
public class MerchantCommentController {

    private final SocialCommentRepository commentRepo;

    public MerchantCommentController(SocialCommentRepository commentRepo) {
        this.commentRepo = commentRepo;
    }

    @GetMapping({"", "/"})
    public String list(@RequestParam(defaultValue = "REVIEW") String targetType, Model model) {
        List<SocialComment> list = commentRepo.findByTargetTypeOrderByCreatedAtDesc(targetType);

        // 评论统计数据
        long totalComments = list.size();
        long showCount = list.stream().filter(c -> "SHOW".equals(c.getStatus())).count();
        long hiddenCount = list.stream().filter(c -> "HIDDEN".equals(c.getStatus())).count();

        model.addAttribute("reviews", list);
        model.addAttribute("comments", list);
        model.addAttribute("total", list.size());
        model.addAttribute("totalComments", totalComments);
        model.addAttribute("showCount", showCount);
        model.addAttribute("hiddenCount", hiddenCount);
        model.addAttribute("currentType", targetType);
        model.addAttribute("pageTitle", "评论管理");
        return "comments";
    }

    @PostMapping("/toggle/{id}")
    public String toggle(@PathVariable Long id, @RequestParam(defaultValue = "REVIEW") String targetType, RedirectAttributes ra) {
        commentRepo.findById(id).ifPresent(c -> {
            c.setStatus("SHOW".equals(c.getStatus()) ? "HIDDEN" : "SHOW");
            commentRepo.save(c);
        });
        ra.addFlashAttribute("success", "评论状态已切换");
        return "redirect:/merchant/comments?targetType=" + targetType;
    }
}
