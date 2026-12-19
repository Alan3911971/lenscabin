package com.lenscabin.merchant.controller;

import com.lenscabin.common.entity.Category;
import com.lenscabin.common.repository.CategoryRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.mvc.support.RedirectAttributes;

import java.util.List;

/** 门店后台 — 商品分类 */
@Controller
@RequestMapping("/merchant/categories")
public class MerchantCategoryController {

    private final CategoryRepository categoryRepo;

    public MerchantCategoryController(CategoryRepository categoryRepo) {
        this.categoryRepo = categoryRepo;
    }

    @GetMapping({"", "/"})
    public String list(Model model) {
        List<Category> list = categoryRepo.findBySiteId(1L);
        model.addAttribute("categories", list);
        model.addAttribute("pageTitle", "商品分类");
        // 指标卡（2026-12-17 列表页标准块）：口径为全量分类，按类型分桶
        long frame = list.stream().filter(c -> "FRAME".equals(c.getCategoryType())).count();
        long lens = list.stream().filter(c -> "LENS".equals(c.getCategoryType())).count();
        long function = list.stream().filter(c -> "FUNCTION".equals(c.getCategoryType())).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("分类总数", list.size()),
                ListStats.stat("镜架类", frame, "accent"),
                ListStats.stat("镜片类", lens),
                ListStats.stat("功能类", function)
        ));
        return "categories";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam String name,
                       @RequestParam(defaultValue = "FRAME") String categoryType,
                       @RequestParam(required = false) String description,
                       @RequestParam(defaultValue = "0") int sortOrder,
                       RedirectAttributes ra) {
        Category c = id != null ? categoryRepo.findById(id).orElse(new Category()) : new Category();
        c.setSiteId(1L);
        c.setName(name);
        c.setCategoryType(categoryType);
        c.setDescription(description);
        c.setSortOrder(sortOrder);
        if (c.getStatus() == null) c.setStatus("ACTIVE");
        categoryRepo.save(c);
        ra.addFlashAttribute("success", "分类已保存：" + name);
        return "redirect:/merchant/categories";
    }
}
