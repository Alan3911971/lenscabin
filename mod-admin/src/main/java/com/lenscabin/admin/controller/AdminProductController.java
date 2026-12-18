package com.lenscabin.admin.controller;

import com.lenscabin.common.entity.Category;
import com.lenscabin.common.entity.Product;
import com.lenscabin.common.repository.*;
import com.lenscabin.common.util.ListStats;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.*;
import java.math.BigDecimal;
import java.time.LocalDateTime;

@Controller
@RequestMapping("/admin/products")
public class AdminProductController {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final SiteRepository siteRepository;

    public AdminProductController(ProductRepository productRepository,
                                  CategoryRepository categoryRepository,
                                  SiteRepository siteRepository) {
        this.productRepository = productRepository;
        this.categoryRepository = categoryRepository;
        this.siteRepository = siteRepository;
    }

    @GetMapping
    public String list(@RequestParam(defaultValue = "0") int page, Model model) {
        Page<Product> products = productRepository.findAll(PageRequest.of(page, 20));
        // 指标卡口径：全量商品（非当前页），真实聚合
        java.util.List<Product> allProducts = productRepository.findAll();
        long activeCount = allProducts.stream().filter(p -> "ACTIVE".equals(p.getStatus())).count();
        long aiTryonCount = allProducts.stream().filter(p -> Boolean.TRUE.equals(p.getAiTryon())).count();
        long lowStockCount = allProducts.stream().filter(p -> p.getStock() != null && p.getStock() < 5).count();
        model.addAttribute("stats", ListStats.of(
                ListStats.stat("商品总数", allProducts.size(), "accent"),
                ListStats.stat("上架中", activeCount, "ok"),
                ListStats.stat("支持 AI 试戴", aiTryonCount),
                ListStats.stat("库存预警(<5)", lowStockCount)
        ));
        model.addAttribute("products", products.getContent());
        model.addAttribute("currentPage", page);
        model.addAttribute("totalPages", products.getTotalPages());
        model.addAttribute("sites", siteRepository.findAll());
        return "admin/products";
    }

    @GetMapping("/add")
    public String addForm(Model model) {
        model.addAttribute("categories", categoryRepository.findAll());
        model.addAttribute("sites", siteRepository.findAll());
        model.addAttribute("product", null);
        return "admin/product-form";
    }

    @GetMapping("/edit/{id}")
    public String editForm(@PathVariable Long id, Model model) {
        Product p = productRepository.findById(id).orElse(null);
        if (p == null) return "redirect:/admin/products";
        model.addAttribute("product", p);
        // ???????????
        model.addAttribute("categories", categoryRepository.findBySiteId(p.getSiteId()));
        model.addAttribute("sites", siteRepository.findAll());
        return "admin/product-form";
    }

    @PostMapping("/save")
    public String save(@RequestParam(required = false) Long id,
                       @RequestParam Long siteId, @RequestParam Long categoryId,
                       @RequestParam String name, @RequestParam(required = false) String mainImage,
                       @RequestParam(required = false) String images,
                       @RequestParam(required = false) String description,
                       @RequestParam BigDecimal price, @RequestParam(required = false) BigDecimal originalPrice,
                       @RequestParam(defaultValue = "0") int stock,
                       @RequestParam(required = false) String brand,
                       @RequestParam(required = false) String frameMaterial,
                       @RequestParam(required = false) String frameColor,
                       @RequestParam(required = false) String frameShape,
                       @RequestParam(defaultValue = "false") boolean aiTryon) {
        Product p;
        if (id != null && id > 0) {
            p = productRepository.findById(id).orElse(new Product());
        } else {
            p = new Product();
            p.setCreatedAt(LocalDateTime.now());
        }
        p.setSiteId(siteId);
        p.setCategoryId(categoryId);
        p.setName(name);
        if (mainImage != null && !mainImage.isBlank()) p.setMainImage(mainImage);
        if (images != null && !images.isBlank()) p.setImages(images);
        p.setDescription(description);
        p.setPrice(price);
        if (originalPrice != null) p.setOriginalPrice(originalPrice);
        p.setStock(stock);
        p.setBrand(brand);
        p.setFrameMaterial(frameMaterial);
        p.setFrameColor(frameColor);
        p.setFrameShape(frameShape);
        p.setAiTryon(aiTryon);
        if (p.getStatus() == null) p.setStatus("ACTIVE");
        p.setUpdatedAt(LocalDateTime.now());
        productRepository.save(p);
        return "redirect:/admin/products";
    }

    @GetMapping("/delete/{id}")
    public String delete(@PathVariable Long id) {
        productRepository.deleteById(id);
        return "redirect:/admin/products";
    }
}
