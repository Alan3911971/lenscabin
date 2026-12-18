package com.lenscabin.admin.controller;

import com.lenscabin.admin.config.SessionUtils;

import com.lenscabin.common.entity.*;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;
import java.util.List;

/**
 * 门店内容管理 Controller（文章/公告/图文）
 */
@Controller
@RequestMapping("/admin/store/content")
public class StoreContentController {

    private final StoreContentRepository contentRepo;
    private final StoreRepository storeRepository;

    public StoreContentController(StoreContentRepository contentRepo,
                                  StoreRepository storeRepository) {
        this.contentRepo = contentRepo;
        this.storeRepository = storeRepository;
    }

    @GetMapping
    public String list(@RequestParam(required = false) String type, Model model) {
        Long storeId = SessionUtils.currentStoreIdOrDefault();
        List<StoreContent> all = contentRepo.findByStoreIdOrderByCreatedAtDesc(storeId);
        List<StoreContent> contents = all;
        if (type != null && !type.isEmpty()) {
            contents = all.stream().filter(c -> type.equals(c.getContentType())).toList();
        }
        long published = all.stream().filter(c -> "PUBLISHED".equals(c.getStatus())).count();
        long draft = all.size() - published;
        long views = all.stream().mapToLong(c -> (long) c.getViewCount()).sum();
        model.addAttribute("contents", contents);
        model.addAttribute("totalCount", all.size());
        model.addAttribute("publishedCount", published);
        model.addAttribute("draftCount", draft);
        model.addAttribute("viewTotal", views);
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("内容总数", all.size()),
                ListStats.stat("已发布", published, "ok"),
                ListStats.stat("草稿", draft, "warn"),
                ListStats.stat("累计浏览", views, "accent")
        ));
        model.addAttribute("type", type);
        model.addAttribute("pageTitle", "内容管理");
        return "admin/store/content-list";
    }

    @GetMapping("/create")
    public String createForm(Model model) {
        model.addAttribute("pageTitle", "新建内容");
        return "admin/store/content-form";
    }

    @PostMapping("/save")
    public String save(@RequestParam String contentType,
                       @RequestParam String title,
                       @RequestParam(required = false) String content,
                       @RequestParam(required = false) String coverImage,
                       @RequestParam(required = false) String summary,
                       @RequestParam(required = false) String tags,
                       @RequestParam String status,
                       RedirectAttributes ra) {
        StoreContent c = new StoreContent();
        c.setStoreId(SessionUtils.currentStoreIdOrDefault());
        c.setContentType(contentType);
        c.setTitle(title);
        c.setContent(content);
        c.setCoverImage(coverImage);
        c.setSummary(summary);
        c.setTags(tags);
        c.setStatus(status);
        contentRepo.save(c);
        ra.addFlashAttribute("success", "内容保存成功");
        return "redirect:/admin/store/content";
    }

    @GetMapping("/edit/{id}")
    public String edit(@PathVariable Long id, Model model) {
        StoreContent c = contentRepo.findById(id).orElse(null);
        model.addAttribute("content", c);
        model.addAttribute("pageTitle", "编辑内容");
        return "admin/store/content-form";
    }

    @PostMapping("/update/{id}")
    public String update(@PathVariable Long id,
                         @RequestParam String contentType,
                         @RequestParam String title,
                         @RequestParam(required = false) String content,
                         @RequestParam(required = false) String coverImage,
                         @RequestParam(required = false) String summary,
                         @RequestParam(required = false) String tags,
                         @RequestParam String status,
                         RedirectAttributes ra) {
        StoreContent c = contentRepo.findById(id).orElse(null);
        if (c != null) {
            c.setContentType(contentType);
            c.setTitle(title);
            c.setContent(content);
            c.setCoverImage(coverImage);
            c.setSummary(summary);
            c.setTags(tags);
            c.setStatus(status);
            contentRepo.save(c);
        }
        ra.addFlashAttribute("success", "内容更新成功");
        return "redirect:/admin/store/content";
    }

    @PostMapping("/delete/{id}")
    public String delete(@PathVariable Long id, RedirectAttributes ra) {
        contentRepo.deleteById(id);
        ra.addFlashAttribute("success", "内容已删除");
        return "redirect:/admin/store/content";
    }
}