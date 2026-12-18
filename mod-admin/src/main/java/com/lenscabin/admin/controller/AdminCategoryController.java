package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Category;
import com.lenscabin.common.repository.CategoryRepository;
import com.lenscabin.common.repository.SiteRepository;
import com.lenscabin.common.util.ListStats;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.time.LocalDateTime;
import java.util.List;

@Controller
@RequestMapping("/admin/categories")
public class AdminCategoryController {

    private final CategoryRepository categoryRepository;
    private final SiteRepository siteRepository;

    public AdminCategoryController(CategoryRepository categoryRepository,
                                   SiteRepository siteRepository) {
        this.categoryRepository = categoryRepository;
        this.siteRepository = siteRepository;
    }


    @GetMapping("/edit/{id}")
    public String edit(@PathVariable Long id, Model model) {
        Category category = categoryRepository.findById(id).orElse(null);
        if (category == null) return "redirect:/admin/categories";
        List<Category> categories = categoryRepository.findAll();
        model.addAttribute("editCategory", category);
        model.addAttribute("categories", categories);
        model.addAttribute("stats", buildStats(categories));
        model.addAttribute("sites", siteRepository.findAll());
        return "admin/categories";
    }
    @GetMapping
    public String list(Model model) {
        List<Category> categories = categoryRepository.findAll();
        model.addAttribute("categories", categories);
        model.addAttribute("stats", buildStats(categories));
        model.addAttribute("sites", siteRepository.findAll());
        return "admin/categories";
    }

    /** 指标卡口径：全部分类的真实聚合（分类总数 / 启用中 / 覆盖站点数）。 */
    private List<java.util.Map<String, Object>> buildStats(List<Category> categories) {
        long active = categories.stream().filter(c -> "ACTIVE".equals(c.getStatus())).count();
        long sites = categories.stream().map(Category::getSiteId).filter(java.util.Objects::nonNull).distinct().count();
        return ListStats.of(
                ListStats.stat("分类总数", categories.size(), "accent"),
                ListStats.stat("启用中", active, "ok"),
                ListStats.stat("覆盖站点", sites)
        );
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam Long siteId, @RequestParam String name,
                       @RequestParam(required = false) String description,
                       @RequestParam(defaultValue = "0") int sortOrder) {
        Category c;
        if (id != null && id > 0) {
            c = categoryRepository.findById(id).orElse(new Category());
        } else {
            c = new Category();
            c.setCreatedAt(LocalDateTime.now());
        }
        c.setSiteId(siteId);
        c.setName(name);
        c.setDescription(description);
        c.setSortOrder(sortOrder);
        c.setStatus("ACTIVE");
        categoryRepository.save(c);
        return "redirect:/admin/categories";
    }


    @GetMapping("/delete/{id}")
    public String delete(@PathVariable Long id) {
        categoryRepository.deleteById(id);
        return "redirect:/admin/categories";
    }
}
